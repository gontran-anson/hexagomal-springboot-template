#!/usr/bin/env bash
# Vérifie les outils (features/) de bout en bout, sur une copie jetable du projet (le projet n'est jamais modifié) :
#   1. ajoute tous les outils (authentification locale comprise) → ./mvnw verify (vrais services : Docker) ;
#   2. génère des modules (tous les types, une référence ; verrouillés par rôle), puis pour chaque base : db:use,
#      DatabaseSchemaTest (migrations et entités sur la vraie base, via Docker) et les tests CRUD ;
#   3. bascule sur Keycloak (auth-keycloak remplace auth-local) → ./mvnw verify ;
#   4. retire tout, revient à H2 : le projet doit être identique au départ (migrations des outils mises à part :
#      elles restent, voir ADR-0010).
# Usage : ./hexa features:verify [base…]   (défaut : toutes — oracle et sqlserver sont lents au premier lancement)
# À lancer après toute modification de features/, de DatabaseConfiguration ou de scripts/Hexa.java.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
DATABASES="${*:-h2 postgres mysql mariadb sqlite oracle sqlserver}"

rsync -a --exclude target --exclude /storage --exclude .git --exclude '/*.db' "$ROOT/" "$WORK/base/"
cp -R "$WORK/base" "$WORK/project"
cd "$WORK/project"
hexa() { java scripts/Hexa.java "$@" > /dev/null; }
mvn_or_fail() { local log="$WORK/$1.log"; shift; ./mvnw -q -B "$@" > "$log" 2>&1 || { tail -80 "$log"; echo "✗ échec (log ci-dessus)"; exit 1; }; }
docker info > /dev/null 2>&1 && DOCKER=1 || { DOCKER=0; echo "⚠️  Docker absent : tests des vrais services et DatabaseSchemaTest ignorés."; }

echo "→ Tous les outils"
hexa feature:add storage cache lock messaging mail auth-local
mvn_or_fail all-tools verify

echo "→ Modules de test"
java scripts/GenerateModule.java Sample label:String count:Integer visits:Long active:Boolean amount:BigDecimal \
    score:Double day:LocalDate seenAt:Instant ext:UUID notes:Text status:Enum=DRAFT,PUBLISHED meetAt:LocalDateTime \
    code:String:unique:max=40 rank:Integer:unique:min=1 > /dev/null
java scripts/GenerateModule.java Tag name:String sample:Sample > /dev/null
java scripts/GenerateModule.java Label name:String parent:Label:optional > /dev/null
# Relations : table de liaison (clé composée) et requêtes en lot, vérifiées sur chaque base.
java scripts/GenerateModule.java --relation add Sample hasMany Tag --on-delete=cascade > /dev/null
java scripts/GenerateModule.java --relation add Sample belongsToMany Label > /dev/null
hexa index:add Sample label seenAt   # index composé, vérifié sur chaque base
hexa search:index Sample             # ?q= par index plein texte (PostgreSQL, MySQL, MariaDB), LIKE ailleurs

for db in $DATABASES; do
  echo "→ Base $db"
  hexa db:use "$db"
  tests='*CrudTest,*RelationTest'
  [ "$db" != h2 ] && tests="DatabaseSchemaTest,$tests"
  [ "$DOCKER" = 0 ] && [ "$db" != h2 ] && [ "$db" != sqlite ] && { echo "   (ignorée : Docker absent)"; continue; }
  mvn_or_fail "db-$db" -pl launcher -am test -Dtest="$tests" -Dsurefire.failIfNoSpecifiedTests=false
  if [ "$db" != h2 ] && ! grep -q 'Skipped: 0' launcher/target/surefire-reports/com.dev.api.DatabaseSchemaTest.txt; then
    echo "✗ DatabaseSchemaTest ignoré pour $db"; exit 1
  fi
done

echo "→ Bascule sur Keycloak"
hexa db:use h2
hexa feature:add auth-keycloak
mvn_or_fail keycloak verify

echo "→ Retour au socle"
java scripts/GenerateModule.java --relation remove Sample tags --yes > /dev/null
java scripts/GenerateModule.java --relation remove Sample labels --yes > /dev/null
java scripts/GenerateModule.java --remove Tag --yes > /dev/null
java scripts/GenerateModule.java --remove Label --yes > /dev/null
java scripts/GenerateModule.java --remove Sample --yes > /dev/null
ls launcher/src/main/resources/db/migration | grep -q index_samples && { echo "✗ migration d'index non supprimée"; exit 1; }
[ -e launcher/src/main/resources/db/vendor ] && { echo "✗ index plein texte non supprimé (db/vendor)"; exit 1; }
hexa feature:remove auth-keycloak storage cache lock messaging mail --yes
# Les migrations des outils restent (déjà appliquées ailleurs, peut-être) : on les retire ici, à la main.
for f in launcher/src/main/resources/db/migration/V*.sql; do [ -e "$WORK/base/$f" ] || rm -f "$f"; done
find . -name target -type d -prune -exec rm -rf {} +
rm -rf storage ./*.db
diff -r "$WORK/base" . || { echo "✗ le projet n'est pas revenu à l'identique (diff ci-dessus)"; exit 1; }

echo "✓ Outils OK"
