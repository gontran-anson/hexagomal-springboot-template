#!/usr/bin/env bash
# Vérifie le générateur de bout en bout, sur une copie jetable du projet (le projet n'est jamais modifié) :
# génère plusieurs modules (tous les types, références, pluriel irrégulier, mots réservés SQL) et toutes les
# relations (hasMany, hasOne, belongsToMany, hasManyThrough, auto-référence, cascade / restrict / preload),
# lance ./mvnw verify, teste les garde-fous et les suppressions, puis relance ./mvnw verify.
# À lancer après toute modification de scripts/GenerateModule.java ou des classes communes qu'il utilise.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

rsync -a --exclude target --exclude /storage --exclude .git "$ROOT/" "$WORK/"
cd "$WORK"
gen() { java scripts/GenerateModule.java "$@" > /dev/null; }
must_fail() { if java scripts/GenerateModule.java "$@" > /dev/null 2>&1; then echo "✗ aurait dû échouer : $*"; exit 1; fi; }
rel() { java scripts/GenerateModule.java --relation "$@" > /dev/null; }

echo "→ Génération"
gen User firstName:String email:String age:Integer active:Boolean balance:BigDecimal birthDate:LocalDate \
    lastLogin:Instant score:Double visits:Long externalRef:UUID
gen Category label:String parent:Category:optional   # auto-référence, facultative
gen Post title:String author:User category:Category
gen Comment content:String post:Post
gen Profile bio:String user:User
gen Tag label:String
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
must_fail Foo parent:Foo:optional other:Ghost    # référence inconnue, même à côté d'une auto-référence
must_fail Foo label:String:optional              # seul un champ référence peut être facultatif

echo "→ Relations"
rel add User hasMany Post --fk=author --on-delete=cascade --preload
rel add Post hasMany Comment --on-delete=restrict
rel add User hasOne Profile
rel add Post belongsToMany Tag
rel add Category hasMany Category --fk=parent --as=children
rel add Category hasManyThrough Comment --through=Post
must_fail --relation add Post hasMany User                # User ne référence pas Post
must_fail --relation add Post belongsToMany Tag           # existe déjà
must_fail --relation add Tag belongsToMany Tag            # pivot vers soi-même
must_fail --relation add Post hasMany Comment --as=title  # champ déjà pris
must_fail --relation remove Post author --yes             # belongsTo : part avec le champ
must_fail --remove Tag --yes                              # encore utilisé par Post.tags
hx() { java scripts/Hexa.java "$@" > /dev/null; }
hx index:add Post title createdAt                         # composé, champ d'AuditableEntity compris
hx index:add Order value                                  # mot réservé SQL
if java scripts/Hexa.java index:add Post title createdAt > /dev/null 2>&1; then echo "✗ index en double accepté"; exit 1; fi
if java scripts/Hexa.java index:add Post ghost > /dev/null 2>&1; then echo "✗ champ inconnu accepté"; exit 1; fi

echo "→ ./mvnw verify (modules générés)"
./mvnw -q -B verify > "$WORK/verify-1.log" 2>&1 || { tail -80 "$WORK/verify-1.log"; exit 1; }

echo "→ Suppression"
for r in "User posts" "Post comments" "User profile" "Post tags" "Category children" "Category comments"; do rel remove $r --yes; done
grep -rq --exclude-dir=target "hexa:begin relation" domain application infrastructure launcher && { echo "✗ repères de relation restants"; exit 1; }
ls launcher/src/main/resources/db/migration | grep -q create_post_tags && { echo "✗ table de liaison non supprimée"; exit 1; }
java scripts/GenerateModule.java --remove Comment --yes > /dev/null
java scripts/GenerateModule.java --remove Profile --yes > /dev/null
java scripts/GenerateModule.java --remove Post --yes > /dev/null
java scripts/GenerateModule.java --remove User --yes > /dev/null   # plus référencé : autorisé
test ! -d domain/src/main/java/com/dev/api/post
ls launcher/src/main/resources/db/migration | grep -q 'create_posts\|index_posts' && { echo "✗ migration non supprimée"; exit 1; }

echo "→ ./mvnw verify (après suppression)"
./mvnw -q -B verify > "$WORK/verify-2.log" 2>&1 || { tail -80 "$WORK/verify-2.log"; exit 1; }

echo "✓ Générateur OK"
