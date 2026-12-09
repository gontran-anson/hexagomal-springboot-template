# Générateur de module CRUD

Une commande crée un module complet, de l'entrée HTTP jusqu'à la table SQL, **tests compris**, en respectant
toutes les règles de l'architecture :

```bash
./hexa module:create User firstName:String email:String age:Integer
./mvnw verify
```

C'est tout : `POST/GET/PUT/DELETE /users` fonctionnent, sont documentés dans `/docs` (Javadoc générée, voir [API-DOC.md](API-DOC.md)), et testés.

> Le générateur est un fichier Java exécuté directement par le JDK (Java 11+) : rien à installer, et ça marche
> à l'identique sous macOS, Linux et Windows. À lancer **depuis la racine du projet**.

## Syntaxe

```
./hexa module:create <Modèle> <champ:Type>... [--plural=<Pluriel>] [--access=roles|authenticated|public]
./hexa module:remove <Modèle> [--yes]
```

| Élément | Règle | Exemple |
| --- | --- | --- |
| `<Modèle>` | PascalCase, singulier | `User`, `BlogPost` |
| `<champ>` | camelCase. Interdits : `id` (généré automatiquement), mots-clés Java, `command`, `model`, `entity`, `request`, `page`, `size`, `createdAt`, `updatedAt` | `firstName` |
| `<Type>` | `String` `Integer` `Long` `Double` `Boolean` `BigDecimal` `LocalDate` `Instant` `UUID` | `age:Integer` |
| `<Type>` = un modèle | **Référence** vers un module déjà généré (voir [Relations](#relations-entre-modèles)) | `author:User` |
| `--plural` | Pluriel irrégulier (par défaut : règles anglaises simples, `Category` → `Categories`) | `--plural=People` |
| `--access` | Avec l'outil d'authentification seulement : qui peut appeler le module. `roles` (défaut) : `@PreAuthorize` par action et rôles `post:read…delete` créés par la migration, donnés au profil `admin` ; `authenticated` : tout compte connecté ; `public` : sans jeton. Sans l'option, la question est posée ([AUTH.md](AUTH.md)) | `--access=public` |

**Il n'écrase jamais rien** : si un seul des fichiers à créer existe déjà (ou si une migration crée déjà la
table), il s'arrête sans rien écrire.

## Ce qui est généré

Pour `./hexa module:create BlogPost title:String` (package `blogpost`, route `/blog-posts`, table `blog_posts`) — 14 fichiers :

| Module | Fichier | Rôle |
| --- | --- | --- |
| domain | `model/BlogPost.java` | Le modèle (record immuable, champs obligatoires) |
| domain | `port/api/BlogPostServicePort.java` | Port API (ce que le contrôleur appelle) : `create` `get` `list` `update` `delete` + record `Command` |
| domain | `service/BlogPostService.java` | Son implémentation : la logique métier (vérifie l'existence, les références…) |
| domain | `port/spi/BlogPostPersistencePort.java` | Port SPI de persistance — étend `CrudPersistencePort<BlogPost, UUID>` |
| domain (test) | `service/BlogPostServiceTest.java` | 7 tests unitaires (8 avec références), persistance en mémoire |
| infrastructure | `adapter/BlogPostEntity.java` | Entité JPA (hérite de `AuditableEntity` : `created_at`, `updated_at`) |
| infrastructure | `adapter/BlogPostSpringDataRepository.java` | Repository Spring Data (package-private) |
| infrastructure | `adapter/BlogPostJpaAdapter.java` | Adaptateur — étend `JpaCrudAdapter`, implémente le port SPI |
| application | `controller/BlogPostRequest.java` `BlogPostResponse.java` | Contrat JSON, validation (`@NotBlank` / `@NotNull`), champs documentés (`@param`) |
| application | `controller/BlogPostController.java` | La ressource `/blog-posts` : 5 méthodes, une par endpoint, avec leur Javadoc et leurs `throws` (= la doc `/docs`) |
| launcher | `BlogPostConfiguration.java` | `@Bean BlogPostServicePort` : le service reçoit ses ports SPI |
| launcher (test) | `BlogPostCrudTest.java` | Test fonctionnel HTTP : cycle de vie complet (ligne conservée après suppression), 400, 404 (+ 422 et référence vers un supprimé) |
| launcher (resources) | `db/migration/V<horodatage>__create_blog_posts.sql` | La table, ses clés étrangères et leurs index — valable sur toutes les bases (`${uuid}`, `${instant}`… : voir [OUTILS.md §9](OUTILS.md#9-migrations-sql-flyway)) |

Le package racine est détecté automatiquement (celui de la classe `@SpringBootApplication`).

## Endpoints produits

| Méthode | Route | operationId | Succès | Erreurs |
| --- | --- | --- | --- | --- |
| POST | `/blog-posts` | `createBlogPost` | `201` + `Location` + corps | `400` validation, `422` référence inconnue |
| GET | `/blog-posts?page=0&size=20` | `listBlogPosts` | `200` page (`items`, `page`, `size`, `totalElements`, `totalPages`) | — |
| GET | `/blog-posts/{id}` | `getBlogPost` | `200` | `404` |
| PUT | `/blog-posts/{id}` | `updateBlogPost` | `200` (remplacement complet) | `400`, `404`, `422` |
| DELETE | `/blog-posts/{id}` | `deleteBlogPost` | `204` (suppression logique) | `404` |

Toutes les erreurs sont au format `application/problem+json` (voir [OUTILS.md](OUTILS.md#1-erreurs--exceptions-métier-et-controller-advice)).

## Relations entre modèles

```bash
./hexa module:create User name:String
./hexa module:create Category label:String
./hexa module:create Post title:String author:User category:Category
```

`author:User` produit un champ **`authorId`** (`UUID`) : un modèle en référence un autre **par son identifiant**,
jamais par objet. Chaque module reste indépendant (pas de chargement en cascade, pas de `@ManyToOne` qui
traverse les frontières entre fonctionnalités).

| Couche | Ce que la référence produit |
| --- | --- |
| Domaine | `PostService` reçoit `UserPersistencePort` ; `create` / `update` refusent un `authorId` inconnu → `BusinessRuleException` (**422**) |
| SQL | `"author_id" UUID NOT NULL REFERENCES "users" ("id")` + un index sur `author_id` |
| Suppression | Supprimer un `User` référencé par un `Post` est permis (suppression logique) : le `Post` garde son `authorId`, mais aucun nouveau `Post` ne peut viser ce `User` (**422**) |
| Tests | Unitaire : refus d'une référence inconnue. Fonctionnel : 422 sur référence inconnue, référence conservée puis refusée après suppression du parent |

Contraintes :

- le modèle référencé doit **déjà avoir été généré** (le générateur lit sa table dans son entité, et le test
  fonctionnel utilise son `UserCrudTest.createOne(...)` pour créer un `User` réel) ;
- pas d'**auto-référence** (`parent:Category` dans `Category`) : une colonne obligatoire vers sa propre table
  empêche de créer la première ligne. À écrire à la main avec un champ optionnel.

Lister les posts d'un auteur (`GET /posts?authorId=…`) : ajouter `Page<Post> findByAuthorId(UUID, PageQuery)` au
port SPI, son implémentation dans `PostJpaAdapter` (méthode Spring Data `findByAuthorId(UUID, Pageable)`), une
méthode `listByAuthor` sur `PostServicePort` + `PostService`, et une méthode du contrôleur.

## Supprimer un module

```bash
./hexa module:remove Post          # liste ce qui sera supprimé et demande confirmation
./hexa module:remove Post --yes    # sans question (CI, scripts)
```

Supprime les packages `com.dev.api.post` des 4 modules (main **et** test, y compris le code ajouté à la main
dedans) et la migration `V*__create_posts.sql`.

- **Refuse** si un autre module l'utilise encore (ex. supprimer `User` alors que `Post` le référence) : il
  liste les fichiers concernés.
- ⚠️ Supprimer la migration est sans risque en dev (H2 en mémoire). Si elle a déjà été appliquée sur une base
  partagée (recette, prod), **ne pas la supprimer** : ajouter une migration `DROP TABLE`.

## Après la génération : le code est à vous

Le générateur produit un **point de départ**, pas une boîte noire : il n'y a rien à « régénérer », on modifie
les fichiers comme du code écrit à la main. Les ajustements les plus courants :

| Besoin | Où |
| --- | --- |
| Une règle métier (« l'âge doit être ≥ 18 ») | Constructeur compact du modèle → `throw new BusinessRuleException(...)` (→ 422) |
| Une contrainte de format (« email valide ») | Annotation sur `XxxRequest` (`@Email`, `@Size`…) (→ 400) |
| Un champ optionnel | Retirer `@NotNull` du `Request`, le `requireNonNull` du modèle, `nullable = false` de l'entité, **et** une migration `ALTER TABLE … ALTER COLUMN … DROP NOT NULL` |
| Un nouveau champ | Modèle, `Request`, `Response`, entité, `Command` du port API **+ une nouvelle migration** `ALTER TABLE … ADD COLUMN` |
| Une unicité (« email unique ») | Vérifier dans le service (`existsByEmail`, qui ignore les supprimés) → `ConflictException` ; garantie en base sur PostgreSQL : index unique **partiel** `… WHERE "deleted_at" IS NULL` (voir [ADR-0009](adr/0009-suppression-logique.md)) |
| Une requête de recherche | Méthode sur le port SPI + implémentation dans `XxxJpaAdapter` + méthode sur le port API et le service + méthode du contrôleur |
| Une opération inutile (pas de DELETE) | Supprimer la méthode du contrôleur, du port API et du service, et les tests associés |
| Une modification partielle | Une méthode nommée par l'intention (`rename`, `archive`) sur le port API plutôt qu'un PATCH générique |

⚠️ Hibernate vérifie le schéma au démarrage (`ddl-auto: validate`) : une entité modifiée sans migration fait
échouer `./mvnw verify` — c'est voulu (ADR-0005).

## Limites connues

- **Update/Delete non transactionnels** : « existe ? puis enregistre » fait deux appels. Sans conséquence pour
  un CRUD simple ; voir [OUTILS.md › Transactions](OUTILS.md#transactions) pour un service qui écrit plusieurs fois.
- **Référencer un module écrit à la main** : son test fonctionnel doit exposer `public static final String PATH`
  et `public static String createOne(FunctionalTest api)`, comme les tests générés.

## Maintenance du générateur

Après toute modification de `scripts/GenerateModule.java` (ou des classes communes qu'il utilise :
`CrudPersistencePort`, `JpaCrudAdapter`, `InMemoryCrudPersistence`, `FunctionalTest`…) :

```bash
./hexa generator:verify
```

Sur une copie jetable du projet, il génère des modules couvrant tous les types, les références, un pluriel
irrégulier et des mots réservés SQL, lance `./mvnw verify`, vérifie les garde-fous et la suppression, puis
relance `./mvnw verify`. Le projet lui-même n'est jamais modifié.
