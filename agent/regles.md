# Règles

À appliquer à tout code écrit ou modifié. Chaque règle renvoie à sa décision (`docs/adr/`).

## Domaine et ports

- `domain` reste en Java pur : son `pom.xml` n'a aucune dépendance de compilation (ni Spring, ni JPA, ni Jackson, ni Lombok).
- Ce que le contrôleur appelle = un **port API** par ressource, `domain/…/<fonctionnalité>/port/api/<Res>ServicePort`,
  implémenté par `domain/…/service/<Res>Service` (`final`, ports SPI reçus par le constructeur) et déclaré en
  `@Bean` typé par le port dans `launcher/…/<Fonctionnalité>Configuration` (ADR-0006).
- Ce que le domaine appelle dehors = un **port SPI** dans `domain/…/port/spi/`, implémenté par un adaptateur dans
  `infrastructure/…/adapter/`.
- Erreurs métier : le domaine lève `NotFoundException` (404), `ConflictException` (409) ou `BusinessRuleException`
  (422) ; `ApiExceptionHandler` les traduit (ADR-0004).

## Contrôleurs et doc d'API

- Un contrôleur par ressource, une méthode par endpoint, nommée verbe + ressource (`createUser`, unique) ; des DTO
  aux noms uniques dans toute l'API (ADR-0003). Chaque méthode appelle un port API, et laisse remonter les erreurs.
- Listes : `PageQuery` en entrée (tri `Sorting.parse` sur une liste blanche, filtres `in` / `between`),
  `PageResponse` en sortie.
- La Javadoc des contrôleurs et des DTO **est** la doc publique (`/docs`, ADR-0008) : 1re phrase = titre, `@param`
  avec un exemple réaliste (`Ex. {@code …}`), `@return`, et chaque erreur métier en `throws X` + `@throws X <quand>`.
  Notes internes en commentaires `//`. La doc vient de la Javadoc seule (pas d'annotation OpenAPI).

## Persistance et migrations

- Persistance : le port étend `CrudPersistencePort`, l'adaptateur `JpaCrudAdapter`, l'entité `AuditableEntity`.
  L'entité JPA reste dans `infrastructure` ; chaque colonne est nommée (`@Column(name = …)`).
- Suppression logique partout (ADR-0009) : toute table a `deleted_at` ; une requête native ajoute
  `deleted_at IS NULL` ; une unicité = index partiel `WHERE deleted_at IS NULL`.
- Verrouillage optimiste (ADR-0013) : le modèle porte `Long version` (`null` = pas encore enregistré) ; une
  modification repart de la version lue (`new X(id, …, current.version())`), jamais de `null`.
- Liste : `?q=` cherche dans les champs texte (`PageQuery.search`). Une entité dont on doit tracer les changements
  porte `@Journaled` (journal `change_log`). Un modèle généré se construit avec `version` puis `audit`
  (`null, null` pour un nouveau ; `current.version(), current.audit()` pour une modification).
- Un nouvel enregistrement prend son id de `Uuids.v7()` (UUID v7, dans l'ordre de création) ; `UUID.randomUUID()`
  reste pour un secret (jeton), qu'un v7 daterait.
- `PATCH` passe par `MergePatch` puis le même `update` que `PUT` : une règle métier va dans le service, une seule
  fois. Un champ ajouté à `XRequest` l'est aussi à `XRequest.of`. `Idempotency-Key` : géré par `IdempotencyFilter`.
- Un changement de schéma = une **nouvelle** migration (`./hexa migration:create`) ; une migration appliquée est
  définitive et `ddl-auto` reste `validate` (ADR-0005). SQL portable : identifiants `"entre_guillemets"` en
  minuscules, types `VARCHAR(n)`, `NUMERIC(p, s)`, `DATE`, `${uuid}` `${instant}` `${boolean}` `${double}`
  `${bigint}` `${integer}` `${text}` `${datetime}`.

## Relations (ADR-0012)

- Un modèle en référence un autre par un `UUID xxxId` + clé étrangère, déclaré à la création du module
  (`author:User`, `parent:Category:optional`) ; le domaine manipule des identifiants, jamais d'objets.
- hasMany, hasOne, belongsToMany, hasManyThrough : `./hexa relation:add` (preload `?include=`, sous-ressource,
  `--on-delete=keep|cascade|restrict`).
- Une relation se charge en lot, une requête pour toute la liste ; une suppression passe par `DeletionRulesPort`.

## Outils et configuration (ADR-0007, ADR-0010)

- Base de données : `./hexa db:use <base>`. Outils : `./hexa feature:add <outil>` (`./hexa feature:list`).
- Les blocs `hexa:begin` / `hexa:end` appartiennent à `./hexa` : écrire autour, jamais dedans.
- Fichiers, cache, verrous, messages, e-mails, transactions : injecter `ObjectStoragePort`, `FileServicePort`,
  `CachePort`, `LockPort`, `MessagePublisherPort` (handlers : `@Bean MessageHandler`), `MailPort`, `TransactionPort`.
  Les clients techniques (S3, Redis, RabbitMQ) restent dans `common/adapter` ; la technologie se choisit par
  `app.<outil>.driver`.
- `MessagePublisherPort.publish` écrit dans l'outbox, dans la transaction : publier dans la même transaction que
  la modification qu'il annonce. Livraison au moins une fois : un `MessageHandler` supporte un doublon.
- Tâche planifiée sur plusieurs instances : `@Scheduled` + `LockPort.runOnce` (driver `redis`).

## Authentification (si l'outil auth est installé, ADR-0011)

- Tout endpoint demande un compte connecté, sauf ceux de `app.auth.public-paths`.
- Droit fin : `@PreAuthorize("hasAuthority('<ressource>:<action>')")` sur la méthode du contrôleur ; le rôle est créé
  par une migration (`INSERT INTO "roles"`, et `"profile_roles"` pour le profil `admin`).
- L'appelant : `@AuthenticationPrincipal AuthenticatedAccount`. Comptes, profils, rôles : `AccountServicePort`,
  `AccessServicePort` ; les identités et mots de passe vivent dans l'outil auth seulement.

## Tests

- Test unitaire de service : sans Spring, avec des faux en mémoire (`InMemoryCrudPersistence`,
  `fake/InMemory<M>Persistence`, `InMemoryObjectStorage`…), sans mocks.
- Test fonctionnel d'endpoint : `extends FunctionalTest`, en HTTP sur l'application réelle (H2 en mémoire).
- Une règle métier ajoutée vient avec son test unitaire : le domaine garde 70 % de lignes couvertes par ses
  propres tests (sinon `./mvnw verify` échoue). Imports inutiles ou espaces en fin de ligne : `./mvnw spotless:apply`.

## Outillage

- Après une modification de `scripts/GenerateModule.java` ou des classes communes qu'il génère : `./hexa generator:verify`.
- Après une modification de `features/` : `./hexa features:verify`.
