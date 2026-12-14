# API — template Spring Boot hexagonal

Template de microservice Spring Boot 4 / Java 17 en **architecture hexagonale stricte** (ports & adaptateurs).
Il démarre sans rien installer (H2 en mémoire) et reste **léger** : on n'ajoute que ce dont le projet a besoin.

- **Le socle** : health check, ping, uptime ; sondes, métriques Prometheus, traces OpenTelemetry ; erreurs uniformes (RFC 9457), pagination, persistance CRUD générique
  (JPA) avec **suppression logique**, transactions, migrations SQL (Flyway) ;
- **la base de données au choix**, changeable à tout moment : `./hexa db:use h2 | postgres | mysql | mariadb |
  sqlite | oracle | sqlserver` — les migrations s'écrivent une fois pour toutes les bases ;
- **des outils optionnels**, ajoutés par une commande avec leur code, leurs dépendances et leur configuration
  (`./hexa feature:add <outil>`), au code identique quelle que soit la technologie derrière :
  - `storage` : **stockage d'objets** (disque local ou S3 : AWS, MinIO, RustFS, R2…) et **upload** sécurisé (`/files`) ;
  - `cache` : façon BentoCache — mémoire + Redis, bus d'invalidation, anti-ruée, période de grâce ;
  - `lock` : **verrous** (mémoire ou Redis) ;
  - `messaging` : **messages**, publication / abonnement (mémoire ou RabbitMQ, avec file d'erreurs) ;
- une **documentation d'API** interactive (Scalar, `/docs`) écrite… dans la Javadoc ;
- un **générateur** qui crée un module CRUD complet (contrôleur → port API → service → port SPI → table SQL,
  tests compris) en une commande, avec relations entre modèles, et qui sait aussi le supprimer.

Dépôt : <https://github.com/gontran-anson/hexagomal-springboot-template>

## Créer un projet

Une commande (prérequis : git, Java 17+) — elle télécharge le template dans `./mon-projet` et lance l'assistant :

```bash
curl -fsSL https://raw.githubusercontent.com/gontran-anson/hexagomal-springboot-template/main/create.sh | sh -s mon-projet
```

Sans nom (`… | sh`), le dossier est demandé. Le script ([create.sh](create.sh)) vérifie git et Java, refuse un dossier
existant, clone le template puis lance `./hexa init` ; les réponses se tapent au clavier, même via `curl | sh`.
(`java` seul ne sait pas exécuter un script distant : d'où ce petit lanceur `sh`.)

Windows, ou sans `curl` :

```bash
git clone --depth 1 https://github.com/gontran-anson/hexagomal-springboot-template.git mon-projet
cd mon-projet
hexa init            # ./hexa init sous macOS / Linux
```

L'assistant pose les questions une à une (Entrée = valeur proposée), récapitule, puis applique :

```
  ? Nom du projet (artifactId) [mon-projet] :
  ? groupId Maven [com.example] : com.acme
  ? Package Java racine [com.acme.monprojet] :
  ? Titre de l'API (page /docs) [Mon projet] :
  ? URL du dépôt git (vide = plus tard, ./hexa repo:set) : git@github.com:acme/mon-projet.git
  ? CI (tests, puis image Docker) (github | gitlab | none) [github] :
  ? Base de données (h2 | postgres | mysql | mariadb | sqlite | oracle | sqlserver) [h2] : postgres
  ? Outils à ajouter, séparés par des espaces (cache lock messaging storage) : storage cache
  ? Driver storage (local | s3) [local] :
  ? Driver cache (memory | redis) [memory] : redis
  ? Authentification (…) (aucune | local | keycloak) [aucune] : local
  ? Jeton d'accès (…) (jwt | opaque) [jwt] :
  ? Premier module à générer (vide = aucun) : Product name:String price:BigDecimal
  ? Repartir d'un historique git vierge (supprime celui du template) ? (o/n) [o] :
```

Il renomme le package (sources déplacées), le `groupId`/`artifactId` des 5 `pom.xml`, le nom de l'application, le
titre de la doc, installe la base et les outils choisis (avec leur driver), met l'URL du dépôt partout,
pose la CI de l'hébergeur (GitHub Actions ou GitLab CI), réinitialise git et génère le premier module. Rien n'est modifié avant la confirmation finale.

Ensuite :

```bash
cd mon-projet
./hexa dev           # l'API tourne : http://localhost:8080/docs
./hexa test          # tout est vert
```

## Commandes

Une seule entrée pour tout, `./hexa` (sans argument : la liste) :

```bash
./hexa module:create User firstName:String email:String age:Integer   # → /users, prêt et testé
./hexa module:create Post title:String author:User                    # → /posts, référence un User
./hexa relation:add User hasMany Post --on-delete=cascade              # → ?include=posts, GET /users/{id}/posts
./hexa module:remove Post                                             # retire le module
./hexa feature:list                                                   # outils disponibles / installés
./hexa feature:add storage cache                                      # ajoute des outils (code + pom + yaml + compose)
./hexa feature:add auth-local                                         # authentification (ou auth-keycloak) → docs/AUTH.md
./hexa feature:remove cache                                           # les retire (refusé si le code s'en sert)
./hexa db:use postgres                                                # change de base de données, à tout moment
./hexa migration:create add_phone_to_users                            # migration SQL vide, bien horodatée
./hexa index:add Post status createdAt                                # index (composé) pour les listes filtrées/triées
./hexa repo:set git@github.com:acme/orders-api.git                    # change l'URL du dépôt partout
./hexa ci:use gitlab                                                  # CI GitHub Actions ou GitLab CI (tests, image Docker)
./hexa dev                                                            # lance l'API → http://localhost:8080/docs
./hexa test                                                           # ./mvnw verify
./hexa generator:verify                                               # après une modification du générateur
./hexa features:verify                                                # après une modification d'un outil (features/)
```

| Document | Pour quoi faire |
| --- | --- |
| [agent/](agent/README.md) | **Le guide des agents IA** (Claude, Codex, Cursor…) : philosophie, commandes, règles, glossaire. Lisible aussi par un humain pressé |
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | **Comprendre** l'architecture, les modules, les règles, et **ajouter une fonctionnalité** pas à pas |
| [docs/OUTILS.md](docs/OUTILS.md) | Les outils de base : erreurs, pagination, CRUD, stockage, upload, cache, verrous, messages, e-mails |
| [docs/EXPLOITATION.md](docs/EXPLOITATION.md) | La production : sondes, métriques Prometheus, traces OpenTelemetry, logs JSON |
| [docs/AUTH.md](docs/AUTH.md) | L'authentification (locale ou Keycloak) et les droits : comptes, profils, rôles |
| [docs/API-DOC.md](docs/API-DOC.md) | Documenter l'API : la Javadoc des contrôleurs devient la page `/docs` (Scalar) |
| [docs/GENERATEUR.md](docs/GENERATEUR.md) | Générer un module CRUD complet à partir d'un modèle |
| [docs/TESTS.md](docs/TESTS.md) | La stratégie de test : quoi tester, où, comment |
| [docs/adr/](docs/adr/) | Les décisions d'architecture et leur *pourquoi* (font foi) |

## Démarrer

Prérequis : un JDK 17+. Maven est fourni (`./mvnw`). Docker est **optionnel** : sans lui, les tests contre les
vrais services (base, Redis, RabbitMQ, S3) sont simplement ignorés ; avec `docker compose -f compose.dev.yaml up -d`,
on lance la base et les services choisis ([OUTILS.md](docs/OUTILS.md)).

```bash
./hexa dev                                     # lance l'API sur http://localhost:8080 (recompile les 4 modules)
./hexa test                                    # compile + tous les tests (unitaires, fonctionnels, architecture)
java -jar launcher/target/*.jar                # le jar produit par `./hexa test`, nommé comme le projet
```

Les tests fonctionnels tournent toujours sur H2 et les outils en mémoire, quelles que soient la base et les
technologies choisies : pas besoin de Docker pour `./hexa test`. La vraie base est vérifiée par `DatabaseSchemaTest`.

## Endpoints de base (module `common`)

| Méthode | Route | Réponse | Usage |
| --- | --- | --- | --- |
| GET | `/ping` | `200 {"message":"pong"}` | *Liveness* : le processus répond. Ne touche à rien. |
| GET | `/health` | `200` ou `503` + détail par dépendance | *Readiness* : les dépendances obligatoires (BDD…) répondent. Jamais mis en cache. |
| GET | `/uptime` | `200 {"startedAt","uptime","uptimeSeconds"}` | Depuis quand le service tourne (`uptime` en ISO-8601, ex. `PT1H30M`). |
| POST | `/files` | `201 {"key","url"}` | *Avec l'outil `storage`.* Upload multipart (champ `file`) : png, jpeg, webp, pdf, 10 Mo max, contenu vérifié. [Détails](docs/OUTILS.md#5-upload-de-fichiers--fileserviceport) |
| GET | `/files/{key}` | `200` + contenu | *Avec l'outil `storage`.* Relire un fichier envoyé. |
| DELETE | `/files/{key}` | `204` | *Avec l'outil `storage`.* Supprimer un fichier envoyé. |

Toutes les erreurs sortent en `application/problem+json` (404, 409, 422, 400 avec détail par champ, 500 sans fuite).
⚠️ Aucune authentification n'est fournie : à ajouter avant toute mise en ligne (en particulier pour `/files`).

```json
// GET /health → 503
{ "status": "DOWN",
  "checks": { "database": { "status": "UP" },
              "cache":    { "status": "DOWN", "error": "connection refused" } } }
```

**Documentation de l'API** : [`/docs`](http://localhost:8080/docs) (Scalar, interactive) et spec OpenAPI sur
`/v3/api-docs`, générées depuis la **Javadoc** des contrôleurs ([docs/API-DOC.md](docs/API-DOC.md)). Console H2 sur `/h2-console` (URL JDBC : celle de `application.yaml`, user `sa`). **À désactiver en production** (voir `application.yaml`).

## Structure en un coup d'œil

```
domain/          Le cœur. Java pur, zéro dépendance.   modèle · port/api · service · port/spi
application/     Entrée HTTP (REST).                   contrôleurs → appellent les ports API
infrastructure/  Adaptateurs (BDD…).                   implémentent les ports SPI
launcher/        Assemblage + démarrage.               main · *Configuration · migrations SQL · tests fonctionnels
features/        Outils optionnels et bases.           storage · cache · lock · messaging · db-postgres… (./hexa feature:add, db:use)
hexa, hexa.cmd   Les commandes du projet.              init · module:create · feature:add · db:use · dev · test…
create.sh        Création en une ligne (curl | sh).    supprimé du projet créé par ./hexa init
agent/           Le guide des agents IA.               README (commencer ici) · regles · glossaire
scripts/         Ce que ./hexa appelle.                Hexa.java · GenerateModule.java · SetRepository.java · verify-generator.sh
compose.dev.yaml Services de dev (base, Redis…).       remplis par db:use et feature:add
```

Dans chaque module, le code est rangé **par fonctionnalité** (`com.dev.api.<fonctionnalité>.…`), pas par type technique.
Détails et règles : [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Après `./hexa init`

1. Changer de base si besoin : `./hexa db:use postgres` (voir [OUTILS.md › Changer de base](docs/OUTILS.md#changer-de-base-de-données)).
   `/health` la sondera automatiquement ; les migrations ne changent pas. Ajouter un outil : `./hexa feature:add …`.
2. Ajouter vos fonctionnalités : `./hexa module:create …` pour un CRUD, sinon
   [« Ajouter une fonctionnalité »](docs/ARCHITECTURE.md#ajouter-une-fonctionnalité).
3. Ajouter l'authentification avant toute mise en ligne : `./hexa feature:add auth-local` (ou `auth-keycloak`),
   voir [docs/AUTH.md](docs/AUTH.md). Les modules générés ensuite demandent qui peut les appeler.
