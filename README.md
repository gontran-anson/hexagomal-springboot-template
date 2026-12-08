# API — template Spring Boot hexagonal

Template de microservice Spring Boot 4 / Java 17 en **architecture hexagonale stricte** (ports & adaptateurs).
Il démarre sans rien installer (H2 en mémoire) et fournit :

- un module `common` : health check, ping, uptime, **upload de fichiers** sécurisé ;
- des **outils de base** au code identique quelle que soit la technologie derrière (driver choisi en configuration) :
  - **stockage d'objets** : disque local ou S3 (AWS, MinIO, RustFS, R2…) ;
  - **cache** façon BentoCache : mémoire + Redis, bus d'invalidation, anti-ruée, période de grâce ;
  - **verrous** distribués (mémoire ou Redis) et **transactions** ;
  - **messages** : publication / abonnement (mémoire ou RabbitMQ, avec file d'erreurs) ;
  - erreurs uniformes (RFC 9457), pagination, persistance CRUD générique (JPA) avec **suppression logique**,
    migrations SQL (Flyway) ;
- une **documentation d'API** interactive (Scalar, `/docs`) écrite… dans la Javadoc ;
- un **générateur** qui crée un module CRUD complet (contrôleur → port API → service → port SPI → table SQL,
  tests compris) en une commande, avec relations entre modèles, et qui sait aussi le supprimer.

```bash
java scripts/GenerateModule.java User firstName:String email:String age:Integer   # → /users, prêt et testé
java scripts/GenerateModule.java Post title:String author:User                    # → /posts, référence un User
java scripts/GenerateModule.java --remove Post                                    # retire le module
```

Dépôt : <https://github.com/gontran-anson/hexagomal-springboot-template>

```bash
git clone git@github.com:gontran-anson/hexagomal-springboot-template.git
```

| Document | Pour quoi faire |
| --- | --- |
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | **Comprendre** l'architecture, les modules, les règles, et **ajouter une fonctionnalité** pas à pas |
| [docs/OUTILS.md](docs/OUTILS.md) | Les outils de base : erreurs, pagination, CRUD, stockage, upload, cache, verrous, messages |
| [docs/API-DOC.md](docs/API-DOC.md) | Documenter l'API : la Javadoc des contrôleurs devient la page `/docs` (Scalar) |
| [docs/GENERATEUR.md](docs/GENERATEUR.md) | Générer un module CRUD complet à partir d'un modèle |
| [docs/TESTS.md](docs/TESTS.md) | La stratégie de test : quoi tester, où, comment |
| [CONTEXT.md](CONTEXT.md) | Le glossaire : le vocabulaire du projet, un mot = un sens |
| [docs/adr/](docs/adr/) | Les décisions d'architecture et leur *pourquoi* (font foi) |

## Démarrer

Prérequis : un JDK 17+. Maven est fourni (`./mvnw`). Docker est **optionnel** : sans lui, les tests contre Redis,
RabbitMQ et S3 sont simplement ignorés ; avec `docker compose -f compose.dev.yaml up -d`, on peut lancer l'API sur
les vrais services ([OUTILS.md](docs/OUTILS.md)).

```bash
./mvnw verify                                  # compile + tous les tests (unitaires, fonctionnels, architecture)
java -jar launcher/target/api.jar              # lance l'API (jar produit par `verify`) sur http://localhost:8080

# En dev, avec rechargement du code du launcher uniquement :
./mvnw install -DskipTests                     # une fois, et après chaque modif de domain/application/infrastructure
./mvnw -pl launcher spring-boot:run
```

## Endpoints de base (module `common`)

| Méthode | Route | Réponse | Usage |
| --- | --- | --- | --- |
| GET | `/ping` | `200 {"message":"pong"}` | *Liveness* : le processus répond. Ne touche à rien. |
| GET | `/health` | `200` ou `503` + détail par dépendance | *Readiness* : les dépendances obligatoires (BDD…) répondent. Jamais mis en cache. |
| GET | `/uptime` | `200 {"startedAt","uptime","uptimeSeconds"}` | Depuis quand le service tourne (`uptime` en ISO-8601, ex. `PT1H30M`). |
| POST | `/files` | `201 {"key","url"}` | Upload multipart (champ `file`) : png, jpeg, webp, pdf, 10 Mo max, contenu vérifié. [Détails](docs/OUTILS.md#5-upload-de-fichiers--fileserviceport) |
| GET | `/files/{key}` | `200` + contenu | Relire un fichier envoyé. |
| DELETE | `/files/{key}` | `204` | Supprimer un fichier envoyé. |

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
infrastructure/  Adaptateurs (BDD, S3, Redis, Rabbit). implémentent les ports SPI
launcher/        Assemblage + démarrage.               main · *Configuration · migrations SQL · tests fonctionnels
scripts/         Générateur, outils du template.       GenerateModule.java · verify-generator.sh · SetRepository.java
compose.dev.yaml Redis, RabbitMQ, RustFS en local.     pour essayer les drivers réels
```

Dans chaque module, le code est rangé **par fonctionnalité** (`com.dev.api.<fonctionnalité>.…`), pas par type technique.
Détails et règles : [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Adapter le template à un nouveau projet

1. Pointer vers le dépôt du nouveau projet — une commande, qui met à jour `pom.xml`, ce README et les docs :

   ```bash
   java scripts/SetRepository.java git@github.com:mon-orga/mon-projet.git
   ```

2. Renommer `groupId`/`artifactId` dans les 5 `pom.xml` et le package racine `com.dev.api`
   (garder `ApiApplication` dans le package racine : le scan Spring en dépend).
3. Remplacer H2 par la vraie base : voir [OUTILS.md › Passer à PostgreSQL](docs/OUTILS.md#9-migrations-sql-flyway).
   `/health` la sondera automatiquement ; les migrations ne changent pas.
4. Ajouter vos fonctionnalités : `java scripts/GenerateModule.java …` pour un CRUD, sinon
   [« Ajouter une fonctionnalité »](docs/ARCHITECTURE.md#ajouter-une-fonctionnalité).
5. Ajouter l'authentification (Spring Security) avant toute mise en ligne.
