#!/usr/bin/env bash
# Vérifie les outils (features/) de bout en bout, sur une copie jetable du projet (le projet n'est jamais modifié) :
#   1. ajoute tous les outils → ./mvnw verify (les tests contre les vrais services demandent Docker) ;
#   2. génère des modules (tous les types, une référence), puis pour chaque base : db:use, DatabaseSchemaTest
#      (migrations et entités sur la vraie base, via Docker) et les tests CRUD ;
#   3. retire tout, revient à H2 : le projet doit être identique au départ.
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
hexa feature:add storage cache lock messaging
mvn_or_fail all-tools verify

echo "→ Modules de test"
java scripts/GenerateModule.java Sample label:String count:Integer visits:Long active:Boolean amount:BigDecimal \
    score:Double day:LocalDate seenAt:Instant ext:UUID > /dev/null
java scripts/GenerateModule.java Tag name:String sample:Sample > /dev/null

for db in $DATABASES; do
  echo "→ Base $db"
  hexa db:use "$db"
  tests='*CrudTest'
  [ "$db" != h2 ] && tests="DatabaseSchemaTest,$tests"
  [ "$DOCKER" = 0 ] && [ "$db" != h2 ] && [ "$db" != sqlite ] && { echo "   (ignorée : Docker absent)"; continue; }
  mvn_or_fail "db-$db" -pl launcher -am test -Dtest="$tests" -Dsurefire.failIfNoSpecifiedTests=false
  if [ "$db" != h2 ] && ! grep -q 'Skipped: 0' launcher/target/surefire-reports/com.dev.api.DatabaseSchemaTest.txt; then
    echo "✗ DatabaseSchemaTest ignoré pour $db"; exit 1
  fi
done

echo "→ Retour au socle"
hexa db:use h2
java scripts/GenerateModule.java --remove Tag --yes > /dev/null
java scripts/GenerateModule.java --remove Sample --yes > /dev/null
hexa feature:remove storage cache lock messaging --yes
find . -name target -type d -prune -exec rm -rf {} +
rm -rf storage ./*.db
diff -r "$WORK/base" . || { echo "✗ le projet n'est pas revenu à l'identique (diff ci-dessus)"; exit 1; }

echo "✓ Outils OK"
