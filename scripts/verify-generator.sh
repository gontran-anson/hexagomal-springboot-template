#!/usr/bin/env bash
# Vérifie le générateur de bout en bout, sur une copie jetable du projet (le projet n'est jamais modifié) :
# génère plusieurs modules (tous les types, références, pluriel irrégulier, mots réservés SQL),
# lance ./mvnw verify, teste les garde-fous et la suppression, puis relance ./mvnw verify.
# À lancer après toute modification de scripts/GenerateModule.java ou des classes communes qu'il utilise.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

rsync -a --exclude target --exclude /storage --exclude .git "$ROOT/" "$WORK/"
cd "$WORK"
gen() { java scripts/GenerateModule.java "$@" > /dev/null; }
must_fail() { if java scripts/GenerateModule.java "$@" > /dev/null 2>&1; then echo "✗ aurait dû échouer : $*"; exit 1; fi; }

echo "→ Génération"
gen User firstName:String email:String age:Integer active:Boolean balance:BigDecimal birthDate:LocalDate \
    lastLogin:Instant score:Double visits:Long externalRef:UUID
gen Category label:String
gen Post title:String author:User category:Category
gen Order value:BigDecimal                       # « order » et « value » : mots réservés SQL
gen Person name:String --plural=People
gen BlogPost title:String address2Line:String

echo "→ Garde-fous"
must_fail User other:String                      # existe déjà
must_fail Foo id:String                          # champ réservé
must_fail Foo x:Strin                            # type inconnu
must_fail Foo parent:Foo                         # auto-référence
must_fail Foo owner:Ghost                        # référence vers un modèle inexistant
must_fail --remove User --yes                    # encore référencé par Post

echo "→ ./mvnw verify (modules générés)"
./mvnw -q -B verify > "$WORK/verify-1.log" 2>&1 || { tail -80 "$WORK/verify-1.log"; exit 1; }

echo "→ Suppression"
java scripts/GenerateModule.java --remove Post --yes > /dev/null
java scripts/GenerateModule.java --remove User --yes > /dev/null   # plus référencé : autorisé
test ! -d domain/src/main/java/com/dev/api/post
ls launcher/src/main/resources/db/migration | grep -q create_posts && { echo "✗ migration non supprimée"; exit 1; }

echo "→ ./mvnw verify (après suppression)"
./mvnw -q -B verify > "$WORK/verify-2.log" 2>&1 || { tail -80 "$WORK/verify-2.log"; exit 1; }

echo "✓ Générateur OK"
