# API — template Spring Boot hexagonal

Lire avant de coder : `docs/ARCHITECTURE.md` (règles + « Ajouter une fonctionnalité »), `docs/OUTILS.md`
(erreurs, pagination, CRUD, fichiers), `docs/GENERATEUR.md`, `docs/TESTS.md`, `CONTEXT.md` (glossaire),
`docs/adr/` (font foi).

## Règles impératives

- Nouveau modèle avec CRUD → `./hexa module:create <Modèle> <champ:Type>...` d'abord (référence :
  `author:User`), puis modifier le code généré. Ne pas écrire un CRUD à la main. Retirer : `./hexa module:remove <Modèle>`.
  Toutes les commandes : `./hexa` (init, module:*, feature:*, db:use, migration:create, repo:set, dev, test).
- Après toute modification du générateur ou des classes communes qu'il utilise : `./hexa generator:verify`.
- `domain/pom.xml` n'a **aucune** dépendance compile. Jamais Spring, JPA, Jackson ni Lombok dans le domaine.
- Port API = ce que le contrôleur appelle : une interface par ressource `domain/…/<feature>/port/api/<Res>ServicePort`,
  implémentée par `domain/…/<feature>/service/<Res>Service` (`final`, ports SPI par constructeur). Déclarée en
  `@Bean` (typé par le port API) dans `launcher/…/<feature>/<Feature>Configuration` (ADR-0006).
- Port SPI = ce que le domaine appelle dehors : interface dans `domain/…/<feature>/port/spi/` (persistance : étendre
  `CrudPersistencePort`), implémentée par un adaptateur dans `infrastructure/…/<feature>/adapter/` (persistance :
  étendre `JpaCrudAdapter`, entité qui étend `AuditableEntity`). Suppression logique partout (ADR-0009) : toute table a
  `deleted_at` ; requête native → ajouter `deleted_at IS NULL` ; unicité → index partiel `WHERE deleted_at IS NULL`.
- Outils optionnels (ADR-0010) : stockage, cache, verrous, messages, e-mails, authentification ne sont là qu'après `./hexa feature:add <outil>`
  (`./hexa feature:list`). Base de données : `./hexa db:use <base>`, jamais à la main dans le pom/yaml. Ne pas éditer
  les blocs `hexa:begin`/`hexa:end` ; après une modification de `features/` : `./hexa features:verify`.
- Fichiers, cache, verrous, messages, e-mails, transactions : injecter `ObjectStoragePort`, `FileServicePort`, `CachePort`,
  `LockPort`, `MessagePublisherPort`, `MailPort`, `TransactionPort` (handlers : `@Bean MessageHandler`). Ne pas utiliser S3Client, RedisTemplate ni
  RabbitTemplate hors de `common/adapter` ; technologie choisie par `app.<outil>.driver` (ADR-0007, docs/OUTILS.md).
- Authentification (ADR-0011, docs/AUTH.md) : `auth-local` ou `auth-keycloak`. Tout endpoint demande un compte
  connecté sauf `app.auth.public-paths` ; droit fin = `@PreAuthorize("hasAuthority('<ressource>:<action>')")` sur la
  méthode du contrôleur, le rôle créé par une migration (`INSERT INTO "roles"`, et `"profile_roles"` pour `admin`).
  Appelant : `@AuthenticationPrincipal AuthenticatedAccount`. Comptes, profils, rôles : `AccountServicePort`,
  `AccessServicePort` ; jamais de table d'utilisateurs ni de mot de passe hors de l'outil.
- Un contrôleur par ressource, une méthode par endpoint nommée verbe + ressource (`createUser` = operationId, unique) ;
  DTO aux noms uniques dans toute l'API (ADR-0003). Chaque méthode appelle un port API, jamais un service, un port SPI ni un
  adaptateur. Listes : `PageQuery` en entrée, `PageResponse` en sortie.
- La Javadoc des contrôleurs et DTO **est** la doc d'API (`/docs`, Scalar ; ADR-0008, docs/API-DOC.md) : chaque
  méthode a 1re phrase (titre), `@param`, `@return`, et pour chaque erreur métier possible `throws X` dans la
  signature + `@throws X <quand>` ; chaque champ et paramètre a son `@param` avec un exemple réaliste
  (`Ex. {@code …}`, `<code>{…}</code>` pour du JSON) ; `@response`/`@header` si besoin. Javadoc publique : notes
  internes en `//`. Pas de `{@link}` ni d'annotation OpenAPI (`@Operation`, `@Schema`) dans `application`.
- Erreurs : lever `NotFoundException` / `ConflictException` / `BusinessRuleException` depuis le domaine ;
  jamais de try/catch ni de `ResponseEntity` d'erreur dans un contrôleur (ADR-0004, `ApiExceptionHandler`).
- L'entité JPA ne sort jamais d'`infrastructure`. Colonnes nommées explicitement (`@Column(name = …)`).
- Tout changement de schéma = une **nouvelle** migration (`./hexa migration:create <description>`)
  `launcher/src/main/resources/db/migration/V<yyyyMMddHHmmss>__x.sql`
  (ADR-0005). Ne jamais modifier une migration existante ni repasser `ddl-auto` à autre chose que `validate`.
  SQL valable sur toutes les bases : identifiants `"entre_guillemets"` en minuscules, types `VARCHAR(n)`,
  `NUMERIC(p, s)`, `DATE` ou `${uuid}` `${instant}` `${boolean}` `${double}` `${bigint}` `${integer}`.
- Une référence entre modèles = un `UUID xxxId` + clé étrangère, jamais un objet ou un `@ManyToOne` (ADR-0012).
  belongsTo = un champ à la création (`author:User`, `parent:Category:optional`) ; hasMany, hasOne, belongsToMany,
  hasManyThrough → `./hexa relation:add` (preload `?include=`, sous-ressource, `--on-delete=keep|cascade|restrict`),
  jamais à la main. Une suppression passe par `DeletionRulesPort` ; une relation chargée = en lot, jamais une requête
  par élément.
- Toute nouvelle méthode de service a son test unitaire (fakes : `InMemoryCrudPersistence`, `InMemoryObjectStorage` avec l'outil storage, pas de mocks) ;
  tout nouvel endpoint son test fonctionnel (`extends FunctionalTest`).
- `./mvnw verify` doit passer (inclut `ArchitectureTest`). Si une règle ArchUnit casse, corriger le code, pas la règle.
