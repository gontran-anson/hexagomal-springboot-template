# Glossaire

Un mot = un sens, dans le code comme dans les échanges. Chaque terme métier s'ajoute ici au moment où il entre
dans le code, avec ses synonymes à **éviter**.

## Architecture

**Domaine** :
Le module `domain`. Le métier pur : modèle, ports, services. Ne dépend que du JDK.
_Éviter_ : « core », « business layer ».

**Port API** :
Une interface du domaine **appelée par un adaptateur entrant** (contrôleur, handler de message) pour demander
quelque chose au domaine. Une par ressource : `UserServicePort`. Vit dans `domain/…/port/api/` (ADR-0006).
_Éviter_ : « use case », « interface de service ».

**Port SPI** :
Une interface du domaine **appelée par le domaine** pour joindre l'extérieur (base, fichiers, cache, messages…) :
`UserPersistencePort`, `ObjectStoragePort`. Vit dans `domain/…/port/spi/`.
_Éviter_ : « repository » pour l'interface du domaine (réservé au repository Spring Data de l'adaptateur), « gateway ».

**Service** :
L'implémentation d'un port API, dans `domain/…/service/` : la logique métier (`UserService implements UserServicePort`).
Java pur, ports SPI reçus par le constructeur.

**Adaptateur** :
Une classe technique de `infrastructure/…/adapter/` qui **implémente un port SPI** avec une technologie
(`UserJpaAdapter`, `S3ObjectStorage`, `RedisLock`). Le contrôleur est l'adaptateur **entrant** (module `application`).

**Référence** (belongsTo) :
Un champ `xxxId` d'un modèle qui désigne un autre modèle (ou lui-même), avec clé étrangère. Le domaine ne manipule
que l'identifiant, jamais l'objet (ADR-0012). Référence inconnue ou supprimée → 422 ; les références existantes
restent après une suppression (logique), sauf règle de suppression.
_Éviter_ : « association », « jointure ».

**Relation** :
Un lien navigable entre modèles, déclaré par une référence ou par `./hexa relation:add` : hasMany, hasOne,
belongsToMany (table de liaison), hasManyThrough. Un composant `Relation<M>` la charge en lot.

**Inclure** (preload) :
Ajouter une relation à la réponse avec `?include=` : chargée pour toute la liste en une requête.
_Éviter_ : « eager loading », « fetch join ».

**Sous-ressource** (lazy) :
La relation lue à part, paginée : `GET /users/{id}/posts`.

**Règle de suppression** :
Ce que devient ce qui dépend d'un élément supprimé : `keep`, `cascade`, `restrict` (`OnDelete`, `DeletionRulesPort`).

**Outil** :
Une brique technique optionnelle (stockage, cache, verrous, messages, ou une base de données) rangée dans
`features/<outil>/`, ajoutée au projet par `./hexa feature:add` (base : `./hexa db:use`) et retirée par `feature:remove`.
_Éviter_ : « plugin », « module » (un module est une fonctionnalité métier générée).

**Driver** :
Le choix de l'adaptateur d'un outil commun, par configuration : `app.storage.driver: s3`, `app.cache.driver: redis`… (ADR-0007).

**Contrôleur** :
Un adaptateur entrant HTTP pour **une ressource** (`UserController` → `/users`) ; **une méthode par endpoint**,
nommée verbe + ressource (`createUser`), qui appelle un port API (ADR-0003).

**Fonctionnalité** :
Un découpage métier (`common`, `order`…) présent comme package `com.dev.api.<fonctionnalité>` dans chaque module.
_Éviter_ : « module » pour en parler — « module » désigne les **modules Maven** (`domain`, `application`…).

**Exception métier** :
Une erreur exprimée par le domaine (`NotFoundException`, `ConflictException`, `BusinessRuleException`), sans
notion HTTP. Traduite en statut par `ApiExceptionHandler` (ADR-0004).
_Éviter_ : lever `ResponseStatusException` ou toute exception Spring depuis le domaine.

**Version** / **verrouillage optimiste** :
Numéro augmenté à chaque modification d'un élément (`@Version`). L'API le donne dans `ETag` et le reçoit dans
`If-Match` : modifier une version périmée → `409`. Voir ADR-0013.

**Suppression logique** :
Un `delete` remplit `deleted_at` au lieu d'effacer la ligne ; elle disparaît de l'API mais reste en base (ADR-0009).
_Éviter_ : « archiver » pour ce sens — `archive` est une opération métier visible, distincte de la suppression.

**Migration** :
Un fichier SQL `V<horodatage>__<description>.sql` appliqué par Flyway. Seule source du schéma (ADR-0005).
Une migration appliquée ne se modifie jamais.

**Module généré** :
Une fonctionnalité CRUD créée par `./hexa module:create`. Après génération, c'est du code ordinaire :
on le modifie, on ne le régénère pas.

## Module `common`

**Ping** :
Preuve que le processus répond (*liveness*). Ne vérifie aucune dépendance.

**Health** (santé) :
Preuve que le service peut **servir** (*readiness*) : toutes les dépendances obligatoires répondent.
`UP` → 200, `DOWN` → 503.

**Sonde** (`HealthProbePort`) :
La vérification d'**une** dépendance obligatoire. Une sonde ne réessaie pas : elle constate. Chaque driver
actif (Redis, RabbitMQ, S3) enregistre la sienne.
Une dépendance optionnelle n'a pas de sonde : sa panne dégrade l'appel concerné, pas tout le service.

**Uptime** :
Temps écoulé depuis le démarrage de la JVM.

**Page** / **PageQuery** :
Une page de résultats / sa demande (numéro à partir de 0, taille 1–100, ordre, filtres `in` / `between`). Types du
domaine, indépendants de Spring Data.

**Objet** / **clé** (`ObjectStoragePort`) :
Un fichier stocké (disque ou bucket S3), désigné par une clé relative `dossier/sous-dossier/nom.ext`.
_Éviter_ : « path » (ce n'est pas forcément un chemin disque), « blob ».

**Fichier envoyé** (`UploadedFile`) :
Un fichier reçu d'un client sur `POST /files`, vérifié par une `UploadPolicy` (type, taille, signature) puis
stocké sous `<dossier>/<uuid>.<ext>`. Le nom d'origine n'est jamais utilisé.
_Éviter_ : « pièce jointe », « média » (réservés à un usage métier futur).

**Cache** (`CachePort`) :
Mémoire de valeurs recalculables, à deux niveaux (L1 par instance, L2 Redis partagé). **TTL** : durée de
fraîcheur ; **grâce** : durée pendant laquelle une valeur périmée peut encore être servie si le recalcul échoue.

**Verrou** (`LockPort`) :
Exclusion mutuelle autour d'un travail, avec un **bail** (durée après laquelle il expire tout seul).

**Message** / **sujet** :
Un événement JSON publié sur un sujet (`order.placed`) via `MessagePublisherPort`, reçu par les
`MessageHandler` abonnés (motifs `*` / `#`). **DLQ** : la file des messages qu'un handler a rejetés.

## Authentification (outil auth)

**Compte** (`Account`) :
Une personne (ou un service) qui se connecte : identité (e-mail, nom), statut (actif, désactivé), profils et rôles.
Toujours dans notre base, quel que soit le fournisseur. _Éviter_ : « utilisateur » (laissé aux modules métier, ex. `User`).

**Rôle** :
Un droit élémentaire, `ressource:action` (`post:read`). Fixé par les migrations.

**Profil** :
Un groupe nommé de rôles (`admin`, `user`), donné à des comptes. Les **droits effectifs** d'un compte = rôles de ses
profils + rôles ajoutés − rôles retirés.

**Fournisseur d'identité** :
Qui vérifie les identifiants et émet les jetons : l'API elle-même (`auth-local`) ou Keycloak (`auth-keycloak`).

**Session** / **jeton d'accès** / **jeton de renouvellement** :
Une connexion d'un appareil (auth locale). Le jeton d'accès, court, accompagne chaque requête ; le jeton de
renouvellement, à usage unique, en obtient de nouveaux. _Éviter_ : « session HTTP » (l'API est sans état).

