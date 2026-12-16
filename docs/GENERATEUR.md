# Générateur de module CRUD

Une commande crée un module complet, de l'entrée HTTP jusqu'à la table SQL, **tests compris**, en respectant
toutes les règles de l'architecture :

```bash
./hexa module:create User firstName:String email:String age:Integer
./mvnw verify
```

C'est tout : `POST/GET/PUT/PATCH/DELETE /users` fonctionnent, sont documentés dans `/docs` (Javadoc générée, voir [API-DOC.md](API-DOC.md)), et testés.

> Le générateur est un fichier Java exécuté directement par le JDK (Java 11+) : rien à installer, et ça marche
> à l'identique sous macOS, Linux et Windows. À lancer **depuis la racine du projet**.

## Syntaxe

```
./hexa module:create <Modèle> <champ:Type>... [--plural=<Pluriel>] [--access=roles|authenticated|public]
./hexa module:remove <Modèle> [--yes]
./hexa relation:add <A> hasMany|hasOne|belongsToMany|hasManyThrough <B> [options]   (voir Relations)
./hexa relation:remove <A> <nom> [--yes]
```

| Élément | Règle | Exemple |
| --- | --- | --- |
| `<Modèle>` | PascalCase, singulier | `User`, `BlogPost` |
| `<champ>` | camelCase. Interdits : `id` (généré automatiquement), mots-clés Java, `command`, `model`, `entity`, `request`, `page`, `size`, `sort`, `include`, `version`, `createdAt`, `updatedAt` | `firstName` |
| `<Type>` | `String` (255 caractères au plus) `Text` (texte long) `Integer` `Long` `Double` `Boolean` `BigDecimal` `LocalDate` `LocalDateTime` `Instant` `UUID` | `age:Integer` |
| `Enum=A,B,C` | Énumération : un type `<Modèle><Champ>` du domaine (`PostStatus`), enregistré en clair (`VARCHAR`), filtrable. Valeurs en MAJUSCULES | `status:Enum=DRAFT,PUBLISHED` |
| `<Type>:règle…` | Règles, cumulables (tableau ci-dessous) | `email:String:unique:email` |
| `<Type>` = un modèle | **Référence** (belongsTo) vers un module déjà généré, ou vers lui-même si facultative (voir [Relations](#relations-entre-modèles)) | `author:User` |
| `<Type>:optional` | Référence **facultative** (colonne `NULL` permise). `author:User?` aussi, entre guillemets sous zsh | `parent:Category:optional` |
| `--plural` | Pluriel irrégulier (par défaut : règles anglaises simples, `Category` → `Categories`) | `--plural=People` |
| `--access` | Avec l'outil d'authentification seulement : qui peut appeler le module. `roles` (défaut) : `@PreAuthorize` par action et rôles `post:read…delete` créés par la migration, donnés au profil `admin` ; `authenticated` : tout compte connecté ; `public` : sans jeton. Sans l'option, la question est posée. Un module généré avant l'outil est verrouillé par rôle à son ajout ([AUTH.md](AUTH.md)) | `--access=public` |

### Règles

| Règle | Sur | Effet |
| --- | --- | --- |
| `unique` | `String` `Integer` `Long` `UUID` `LocalDate` `LocalDateTime` `Instant` | Une valeur déjà prise par un autre élément → `409`. Contrôlée par le service (une ligne supprimée garde sa valeur, ADR-0009), colonne indexée |
| `min=N` `max=N` | `String` `Text` : longueur ; `Integer` `Long` : bornes ; `BigDecimal` `Double` : bornes décimales | `@Size` / `@Min` / `@Max` / `@DecimalMin` / `@DecimalMax` → `400`. `String:max=N` : colonne `VARCHAR(N)` (4000 au plus, sinon `Text`) |
| `email` `url` | `String` | Adresse e-mail (`@Email`), URL http(s) → `400` sinon |

Les règles apparaissent dans la doc d'API (`/docs`) ; les tests générés en vérifient une (doublon → `409`, valeur
hors règles → `400`) et leurs exemples les respectent. Un texte long (`Text`) est cherché par `q`, mais ne se trie pas.

**Il n'écrase jamais rien** : si un seul des fichiers à créer existe déjà (ou si une migration crée déjà la
table), il s'arrête sans rien écrire.

## Ce qui est généré

Pour `./hexa module:create BlogPost title:String` (package `blogpost`, route `/blog-posts`, table `blog_posts`) — 16 fichiers,
plus un par référence :

| Module | Fichier | Rôle |
| --- | --- | --- |
| domain | `model/BlogPost.java` | Le modèle (record immuable, champs obligatoires) |
| domain | `port/api/BlogPostServicePort.java` | Port API (ce que le contrôleur appelle) : `create` `get` `list` `update` `delete` `getAll`, `listBy<Relation>` par référence, + record `Command` |
| domain | `service/BlogPostService.java` | Son implémentation : la logique métier (vérifie l'existence, les références…) |
| domain | `port/spi/BlogPostPersistencePort.java` | Port SPI de persistance — étend `CrudPersistencePort<BlogPost, UUID>` |
| domain (test) | `service/BlogPostServiceTest.java` | Tests unitaires, persistance en mémoire |
| domain (test) | `fake/InMemoryBlogPostPersistence.java` | Persistance en mémoire, réutilisée par les tests des modules qui référencent BlogPost |
| infrastructure | `adapter/BlogPostEntity.java` | Entité JPA (hérite de `AuditableEntity` : `created_at`, `updated_at`, `created_by`, `updated_by`) ; `version` (`@Version`, verrouillage optimiste) |
| infrastructure | `adapter/BlogPostSpringDataRepository.java` | Repository Spring Data (package-private) |
| infrastructure | `adapter/BlogPostJpaAdapter.java` | Adaptateur — étend `JpaCrudAdapter`, implémente le port SPI |
| application | `controller/BlogPostRequest.java` `BlogPostResponse.java` | Contrat JSON, validation (`@NotBlank` / `@NotNull`), champs documentés (`@param`) ; la réponse ajoute `version`, `createdAt`, `createdBy`, `updatedAt`, `updatedBy` |
| application | `controller/BlogPostController.java` | La ressource `/blog-posts` : 5 méthodes, une par endpoint, avec leur Javadoc et leurs `throws` (= la doc `/docs`) |
| application | `controller/BlogPostIncludes.java` | Rend les réponses avec les relations demandées (`?include=`), chargées en lot |
| application | `controller/BlogPost<Relation>Relation.java` | Un par référence (`author:User` → `BlogPostAuthorRelation`) : `?include=author` |
| launcher | `BlogPostConfiguration.java` | `@Bean BlogPostServicePort` : le service reçoit ses ports SPI |
| launcher (test) | `BlogPostCrudTest.java` | Test fonctionnel HTTP : cycle de vie complet (ligne conservée après suppression), 400, 404 (+ 422 et référence vers un supprimé) |
| launcher (resources) | `db/migration/V<horodatage>__create_blog_posts.sql` | La table, ses clés étrangères et leurs index — valable sur toutes les bases (`${uuid}`, `${instant}`… : voir [OUTILS.md §9](OUTILS.md#9-migrations-sql-flyway)) |

Le package racine est détecté automatiquement (celui de la classe `@SpringBootApplication`).

## Endpoints produits

| Méthode | Route | operationId | Succès | Erreurs |
| --- | --- | --- | --- | --- |
| POST | `/blog-posts` | `createBlogPost` | `201` + `Location` + corps | `400` validation, `422` référence inconnue |
| GET | `/blog-posts?page=0&size=20&sort=-createdAt&title=…&include=…` | `listBlogPosts` | `200` page (`items`, `page`, `size`, `totalElements`, `totalPages`) ; filtres par champ : égalité (`String`, `Boolean`, `UUID`, `Integer`, `Long`, `LocalDate`, références) et bornes `…From` / `…To` (nombres, dates, `createdAt`) ; `q` : recherche dans les champs texte | `400` include ou tri inconnu |
| GET | `/blog-posts/{id}?include=…` | `getBlogPost` | `200` + `ETag` (la version) | `400`, `404` |
| PUT | `/blog-posts/{id}` (+ `If-Match: "3"` facultatif) | `updateBlogPost` | `200` (remplacement complet) + `ETag` | `400`, `404`, `409` version périmée, `422` |
| PATCH | `/blog-posts/{id}` (+ `If-Match` facultatif) | `patchBlogPost` | `200` (seuls les champs envoyés changent) + `ETag` | `400`, `404`, `409`, `422` |
| DELETE | `/blog-posts/{id}` | `deleteBlogPost` | `204` (suppression logique) | `404`, `409` (relation `restrict`) |

Toutes les erreurs sont au format `application/problem+json` (voir [OUTILS.md](OUTILS.md#1-erreurs--exceptions-métier-et-controller-advice)).

## Relations entre modèles

Règle de fond ([ADR-0012](adr/0012-relations-entre-modeles.md)) : le **domaine ne manipule que des identifiants**
(`authorId`), jamais d'objet ni de `@ManyToOne` entre fonctionnalités. Les relations se chargent **en lot** par les
ports API, et s'assemblent dans la réponse JSON :

- **preload** : `GET /posts?include=author,comments.author` (3 niveaux au plus). Une requête par relation pour
  toute la page, jamais une par élément (pas de N+1). Une relation déclarée `--preload` est toujours incluse
  (« prévue par le DTO »). Nom inconnu → `400` avec la liste des relations disponibles ;
- **lazy** : chaque relation a sa sous-ressource paginée, `GET /users/{id}/posts`, chargée seulement si on l'appelle.

| Relation | Déclaration | Ce que ça donne |
| --- | --- | --- |
| **belongsTo** | un champ du modèle, à sa création : `author:User`, `parent:Category:optional` | colonne `author_id` + clé étrangère + index ; `?include=author` |
| **hasMany** | `relation:add User hasMany Post` (Post doit référencer User) | `?include=posts`, `GET /users/{id}/posts` |
| **hasOne** | `relation:add User hasOne Profile` (Profile doit référencer User) | `?include=profile`, `GET /users/{id}/profile` (404 s'il n'y en a pas) |
| **belongsToMany** | `relation:add Post belongsToMany Tag` | table de liaison `post_tags`, `?include=tags`, `GET /posts/{id}/tags`, `PUT` / `DELETE /posts/{id}/tags/{tagId}` |
| **hasManyThrough** | `relation:add Country hasManyThrough Post --through=User` (User → Country, Post → User) | `?include=posts`, `GET /countries/{id}/posts` |

```bash
./hexa module:create User name:String country:Country:optional
./hexa module:create Post title:String author:User
./hexa relation:add User hasMany Post --on-delete=cascade --preload
./hexa relation:add Post belongsToMany Tag
./hexa relation:add Category hasMany Category --fk=parent --as=children     # auto-référence
./hexa relation:remove User posts
```

| Option | Rôle |
| --- | --- |
| `--as=<nom>` | Nom de la relation (`?include=`, champ JSON, chemin). Par défaut : `posts`, `profile`, `tags` |
| `--fk=<champ>` | Le champ de B qui référence A, s'il y en a plusieurs (`Message sender:User recipient:User` → `--fk=sender`). hasManyThrough : le champ de B vers C |
| `--through=<C>` `--through-fk=<champ>` | hasManyThrough : le modèle intermédiaire, et son champ vers A |
| `--on-delete=keep\|cascade\|restrict` | hasMany / hasOne : à la suppression de A, ses B gardent leur référence (défaut), sont supprimés aussi (récursivement), ou la suppression est refusée (`409`) tant qu'il en reste. Appliqué dans **une** transaction |
| `--preload` | Toujours incluse dans les réponses de A |

**Ce que `relation:add` écrit** : surtout des fichiers nouveaux, nommés `<A><Nom>…`. Le composant
`<A><Nom>Relation` (preload), le contrôleur `<A><Nom>Controller` (sous-ressource), le test fonctionnel
`<A><Nom>RelationTest`, et selon le cas la règle de suppression `<A><Nom>Configuration`, ou, pour belongsToMany,
le port, le service, l'adaptateur, la migration de la table de liaison et leurs tests. Dans le code existant, il
ne touche qu'à :

- `<A>Response`, entre repères `hexa:begin relation-<nom>` : le champ typé, documenté dans `/docs`, absent du JSON
  s'il n'est pas inclus ;
- la doc du paramètre `include` du contrôleur de A ;
- avec `cascade` / `restrict` : le test « un A supprimé reste référencé » de B, désactivé (il ne vaut plus).

`relation:remove` défait exactement cela (refusé si du code ajouté à la main utilise encore la relation). Une
relation belongsTo part avec son champ.

Ce qui est généré pour une référence `author:User` :

| Couche | Ce que la référence produit |
| --- | --- |
| Domaine | `PostService` reçoit `UserPersistencePort` ; `create` / `update` refusent un `authorId` inconnu → `BusinessRuleException` (**422**). `listByAuthor(ids)` et `listByAuthor(ids, page)` servent l'autre côté (`User hasMany Post`) |
| SQL | `"author_id" UUID NOT NULL REFERENCES "users" ("id")` + un index sur `author_id` (sans `NOT NULL` si facultative) |
| Application | `PostAuthorRelation` : `?include=author` ; `PostResponse.author` |
| Suppression | Un `User` supprimé (logiquement) reste référencé par ses `Post`, sauf règle `--on-delete` ; aucun nouveau `Post` ne peut le viser (**422**) |
| Tests | Unitaire : référence inconnue refusée, `listByAuthor`. Fonctionnel : 422, référence conservée après suppression, `?include=author` |

Contraintes :

- le modèle référencé doit **déjà avoir été généré** ; une auto-référence (`parent:Category`) est forcément
  facultative, sinon la première ligne ne pourrait jamais être créée ;
- belongsToMany d'un modèle vers lui-même (abonnés…) : table de liaison à écrire à la main ;
- un module généré avant les relations (sans `<M>Includes`) ne peut pas en recevoir : le regénérer.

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

- **`unique` sous forte concurrence** : le service vérifie puis enregistre ; deux créations simultanées de la même
  valeur peuvent passer. Pour une garantie en base : index unique partiel (`WHERE "deleted_at" IS NULL`) en
  migration, sur PostgreSQL, SQL Server ou SQLite.
- **Update/Delete non transactionnels** : « existe ? puis enregistre » fait deux appels. Sans conséquence pour
  un CRUD simple ; voir [OUTILS.md › Transactions](OUTILS.md#transactions) pour un service qui écrit plusieurs fois.
- **Référencer un module écrit à la main** : son test fonctionnel doit exposer `public static final String PATH`,
  `createOne(FunctionalTest api)` et `createOne(FunctionalTest api, String field, String value)`, et son
  domaine un `fake/InMemory<M>Persistence`, comme les modules générés. Ses suppressions ne passent par les règles
  `--on-delete` que s'il appelle `DeletionRulesPort`.
- **Preload d'un hasMany** : tous les enfants des éléments de la page sont chargés (pas de limite par parent). Pour
  des milliers d'enfants par parent, préférer la sous-ressource paginée.

## Maintenance du générateur

Après toute modification de `scripts/GenerateModule.java` (ou des classes communes qu'il utilise :
`CrudPersistencePort`, `JpaCrudAdapter`, `InMemoryCrudPersistence`, `FunctionalTest`…) :

```bash
./hexa generator:verify
```

Sur une copie jetable du projet, il génère des modules couvrant tous les types, les références, un pluriel
irrégulier et des mots réservés SQL, lance `./mvnw verify`, vérifie les garde-fous et la suppression, puis
relance `./mvnw verify`. Le projet lui-même n'est jamais modifié.
