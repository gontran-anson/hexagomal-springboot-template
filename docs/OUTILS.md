# Outils de base

Ce que le module `common` fournit à toutes les fonctionnalités. Chaque outil suit la même forme : un **port**
dans le domaine (ce que votre service appelle), un ou plusieurs **adaptateurs** dans `infrastructure` (la
technologie derrière), choisis par une propriété `app.<outil>.driver`. Votre code métier ne change pas quand
on change de technologie. → [ADR-0007](adr/0007-outils-a-drivers.md)

**Le socle reste léger** : erreurs, pagination, CRUD, transactions, migrations, doc d'API et santé sont toujours là.
Le stockage, le cache, les verrous, les messages, les e-mails et l'authentification **ne sont pas installés** : chacun s'ajoute (et se retire) par
une commande, avec son code, ses dépendances Maven, sa configuration et son service Docker de dev.
→ [ADR-0010](adr/0010-outils-optionnels-et-bases-interchangeables.md)

```bash
./hexa feature:list                       # disponibles / installés
./hexa feature:add storage cache          # ajoute le code (features/<outil>/), les dépendances, application.yaml, compose
./hexa feature:remove cache               # retire tout — refusé si votre code utilise encore CachePort
./hexa db:use postgres                    # change de base de données, à tout moment
```

| Outil | Port (domaine) | Drivers (infrastructure) | Propriété | Installation |
| --- | --- | --- | --- | --- |
| [Erreurs](#1-erreurs--exceptions-métier-et-controller-advice) | `exception/*` | `ApiExceptionHandler` (application) | — | socle |
| [Pagination](#2-pagination) | `model/PageQuery`, `model/Page` | `PageResponse` (application) | — | socle |
| [CRUD](#3-crud--crudpersistenceport-et-jpacrudadapter), [transactions](#transactions--transactionport) | `port/spi/CrudPersistencePort`, `port/spi/TransactionPort` | `JpaCrudAdapter`, `SpringTransactionAdapter` | `spring.datasource.*` | socle |
| [Stockage d'objets](#4-stockage-dobjets--objectstorageport) | `port/spi/ObjectStoragePort` | `local` (disque), `s3` (AWS S3, MinIO, RustFS, R2…) | `app.storage.driver` | `feature:add storage` |
| [Upload de fichiers](#5-upload-de-fichiers--fileserviceport) | `port/api/FileServicePort`, `model/UploadPolicy` | `FileController` (application) | — | `feature:add storage` |
| [Cache](#6-cache--cacheport-façon-bentocache) | `port/spi/CachePort` | `memory`, `redis` (+ L1 mémoire + bus) | `app.cache.driver` | `feature:add cache` |
| [Verrous](#7-verrous--lockport) | `port/spi/LockPort` | `memory`, `redis` | `app.lock.driver` | `feature:add lock` |
| [Messages](#8-messages--messagepublisherport-et-messagehandler) | `port/spi/MessagePublisherPort`, `port/api/MessageHandler` | `memory`, `rabbitmq` | `app.messaging.driver` | `feature:add messaging` |
| [Migrations](#9-migrations-sql-flyway) | — | Flyway (`db/migration/*.sql`) | — | socle |
| [E-mails](#10-e-mails--mailport) | `port/spi/MailPort` | `memory` (journal), `smtp` | `app.mail.driver` | `feature:add mail` |
| [Authentification](AUTH.md) | `AuthenticationServicePort`, `AccountServicePort`… | `auth-local` (jetons de l'API) ou `auth-keycloak` | `app.auth.*` | `feature:add auth-local` |
| [Doc d'API](API-DOC.md) | — | springdoc + Scalar, nourris par la Javadoc | `springdoc.*`, `scalar.*` | socle |
| Santé | `port/spi/HealthProbePort` | une sonde par driver actif | — | socle |

Un outil ajouté démarre sur son driver **en mémoire / sur disque** : rien à installer. Pour le vrai service :
`docker compose -f compose.dev.yaml up -d` (l'outil y a ajouté le sien : Redis, RabbitMQ, RustFS), puis changer
le driver dans `application.yaml` (ou par variable d'environnement, ex. `APP_CACHE_DRIVER=redis`).

## 1. Erreurs : exceptions métier et controller advice

**Le domaine dit ce qui ne va pas ; l'adaptateur entrant décide du code HTTP.** Le domaine ne connaît pas HTTP.
→ [ADR-0004](adr/0004-erreurs-problem-detail.md)

| Lever (dans le domaine) | Quand | HTTP |
| --- | --- | --- |
| `NotFoundException("User", id)` | La ressource n'existe pas | 404 |
| `ConflictException("email already used")` | Conflit avec l'état actuel (doublon, verrou occupé…) | 409 |
| `BusinessRuleException("too late to cancel")` | Demande bien formée mais interdite par une règle métier | 422 |
| *(rien : `@Valid` sur le `Request`)* | Format invalide (champ vide, mauvais type…) | 400 + détail par champ |
| *(toute autre exception)* | Bug, panne | 500, message **masqué** (journalisé) |

`ApiExceptionHandler` ([application/…/common/controller/](../application/src/main/java/com/dev/api/common/controller/ApiExceptionHandler.java))
est le **seul** `@RestControllerAdvice`. Il hérite de `ResponseEntityExceptionHandler` : les erreurs de Spring
MVC (JSON illisible, paramètre manquant, 405, 413…) ont déjà leur code standard. Toutes les réponses sont au
format [RFC 9457](https://www.rfc-editor.org/rfc/rfc9457) (`application/problem+json`) :

```json
// 404
{ "type": "about:blank", "title": "Not Found", "status": 404,
  "detail": "User 7f1c… not found", "instance": "/users/7f1c…" }

// 400 — validation
{ "type": "about:blank", "title": "Bad Request", "status": 400,
  "detail": "Validation failed", "instance": "/users",
  "errors": { "email": "must not be blank", "age": "must not be null" } }
```

**Ajouter un type d'erreur** : une classe qui étend `DomainException` dans `domain/…/exception/`, puis une
méthode `@ExceptionHandler` dans `ApiExceptionHandler`. Ne jamais mapper une exception technique (SQL, I/O) :
l'adaptateur la traduit d'abord en exception métier si elle a un sens pour le client.

## 2. Pagination, tri et filtres

```java
PageQuery query = PageQuery.of(page, size)            // page ≥ 0, 1 ≤ size ≤ 100 : les valeurs hors bornes sont ramenées
        .sortedBy(Sorting.parse(sort, SORTABLE))      // ?sort=-createdAt,email ; champ hors SORTABLE → 400
        .in("status", status)                         // status IN (…) ; null ou vide : pas de filtre
        .between("createdAt", from, to);              // bornes incluses ; une borne null est ignorée
Page<User> users = userService.list(query);           // items, page, size, totalElements, totalPages()
return PageResponse.from(users, UserResponse::from);  // contrat JSON commun à toutes les listes
```

`Page` et `PageQuery` sont des types du **domaine** : il ne connaît pas `org.springframework.data.domain.Page`.
La taille maximale (100) empêche un client de charger une table entière en une requête.

- Un champ est le **nom Java** du modèle (`authorId`, `createdAt`) ; le contrôleur n'accepte que des champs
  connus (`SORTABLE`, un paramètre par filtre), jamais un nom venu tel quel du client.
- `JpaCrudAdapter` traduit l'ordre en `Sort` (puis `createdAt`, `id` : pages stables) et les filtres en
  `Specification` : le repository Spring Data étend aussi `JpaSpecificationExecutor` (le générateur le fait).
- Le générateur expose, pour chaque champ, un filtre d'égalité (`?email=a,b`) et/ou des bornes
  (`?ageFrom=18&ageTo=30`), plus `createdAtFrom` / `createdAtTo`. Un filtre fréquent sur une grosse table :
  `./hexa index:add User email`.
- Recherche `?q=` : `.search(q, "title", "summary")`, « contient », sans casse, sur les champs texte (`String`,
  `Text` ; le générateur la met dès qu'il y en a un). Aucun index n'aide un « contient » : sur une grosse table,
  `./hexa search:index Post` passe `?q=` par l'**index plein texte** de la base — PostgreSQL (`GIN` sur
  `to_tsvector('simple', …)`), MySQL et MariaDB (`FULLTEXT`). Chaque mot cherché doit **commencer** un mot du texte
  (`exam` trouve « example », pas `xamp`). La commande écrit l'index dans `db/vendor/<base>/` (seule la base
  connectée lit ce dossier) et pose `@FullTextSearch` sur l'entité ; sur les autres bases, `?q=` reste un `LIKE`.
  L'index couvre les champs cherchés, dans leur ordre : les changer demande un nouvel index (migration). Au-delà
  (pertinence, fautes de frappe, langues) : un moteur dédié (OpenSearch).

## 3. CRUD : `CrudPersistencePort` et `JpaCrudAdapter`

**`CrudPersistencePort<T, ID>`** (port SPI) — la persistance générique : `save`, `findById`,
`findAll(PageQuery)`, `existsById`, `deleteById`. Le port d'une fonctionnalité l'étend et ajoute ses requêtes :

```java
public interface UserPersistencePort extends CrudPersistencePort<User, UUID> {
    boolean existsByEmail(String email);
}
```

**`JpaCrudAdapter<M, E, ID>`** (adaptateur) — l'implémentation JPA. L'adaptateur concret ne fournit que la
conversion entité ⇄ modèle :

```java
@Repository
class UserJpaAdapter extends JpaCrudAdapter<User, UserEntity, UUID> implements UserPersistencePort {
    private final UserSpringDataRepository users;

    UserJpaAdapter(UserSpringDataRepository users) { super(users); this.users = users; }

    protected UserEntity toEntity(User model) { return UserEntity.from(model); }
    protected User toModel(UserEntity entity) { return entity.toModel(); }

    public boolean existsByEmail(String email) { return users.existsByEmail(email); }  // requête Spring Data dérivée
}
```

**Intégrité** — `JpaCrudAdapter` traduit toute violation de contrainte SQL (unicité, clé étrangère) en
`ConflictException` : un doublon donne un **409**, pas un 500.

**Verrouillage optimiste** ([ADR-0013](adr/0013-verrouillage-optimiste.md)) — une entité avec `@Version` (le
générateur l'ajoute) refuse d'écraser une modification faite entre-temps : version périmée → `ConflictException`
(409). Côté API : `ETag` sur `GET` / `PUT` / `PATCH`, `If-Match` sur `PUT` / `PATCH` (`ETags.of` / `ETags.version`).

### `PATCH` : modification partielle

Généré avec chaque module, au format JSON Merge Patch (RFC 7396). `MergePatch.apply(UserRequest.of(current), changes)`
part de l'état actuel vu comme une requête complète, y remplace les champs envoyés (`null` efface), refuse un champ
inconnu (400), puis valide comme `@Valid` (400 + `errors`). Le service reçoit ensuite un remplacement ordinaire :
aucune règle métier à écrire deux fois. Sans `If-Match`, la version lue sert de contrôle : une modification
concurrente entre la lecture et l'écriture donne 409.

### `Idempotency-Key` : réessayer sans doublon

`IdempotencyFilter` (socle) : un `POST` ou `PATCH` renvoyé avec la même clé dans les 24 h reçoit la réponse de la
première sans être exécuté à nouveau (`Idempotent-Replayed: true`). La clé vaut pour un compte, une méthode et une
URL ; même clé, autre corps → 422 ; première encore en cours → 409. Seule une réponse 2xx est gardée (table
`idempotency_keys`, purgée toutes les heures). Rien à écrire dans les contrôleurs. Hors champ : `multipart/*`.

**Suppression logique** ([ADR-0009](adr/0009-suppression-logique.md)) — `deleteById` ne détruit rien : Hibernate
remplit `deleted_at` (`@SoftDelete` sur `AuditableEntity`) et toutes les lectures JPA ignorent ensuite la ligne.
Les références existantes vers elle restent valides ; une nouvelle référence est refusée (422). Pièges :

- requête SQL native (`nativeQuery = true`) : ajouter `deleted_at IS NULL` soi-même ;
- unicité : la valeur d'une ligne supprimée reste prise. PostgreSQL :
  `CREATE UNIQUE INDEX "uq_users_email" ON "users" ("email") WHERE "deleted_at" IS NULL;` (impossible sur H2).

**`AuditableEntity`** — superclasse de toute entité : `created_at` / `updated_at` remplis par Hibernate,
`created_by` / `updated_by` (id du compte connecté, si l'outil auth est installé ; sinon `null`), `deleted_at` pour
la suppression logique (la table doit avoir les cinq colonnes ; le générateur les ajoute).
**Auteurs dans l'API** : le modèle généré porte `Audit audit` (dates et auteurs, rempli par la base) ; la réponse
les expose (`createdAt`, `createdBy`, `updatedAt`, `updatedBy`). L'entité les reprend du modèle (`keeping`), donc
une modification sans changement reste sans effet (ni version, ni date).

**Journal des modifications** : `@Journaled` sur une entité → chaque création, modification et suppression ajoute
une ligne à `change_log`, dans la même transaction : entité, id, action, champs changés en JSON
(`{"name": ["avant", "après"]}`), auteur, date. Activé sur les comptes et profils (outil auth). Lecture :
`ChangeLogServicePort.list(table, id, page)` ; par l'API avec l'outil auth (`GET /changes`, rôle `audit:read`). Le journal grossit
avec les écritures : le réserver aux données dont on doit pouvoir dire qui a changé quoi.

**Identifiants** : UUID version 7 (`Uuids.v7()`, RFC 9562), générés par le service à la création. Ils commencent
par leur date de création : triés comme elle, ils s'insèrent en fin d'index de clé primaire au lieu de l'éparpiller
(UUID aléatoire). Un secret (jeton) garde `UUID.randomUUID()`.

`JpaCrudAdapter` trie par `createdAt, id` : sans ordre explicite, une base peut renvoyer les lignes dans un
ordre différent d'une page à l'autre (doublons, trous).

### Transactions : `TransactionPort`

Chaque appel à un port de persistance est atomique, mais un service qui en enchaîne **plusieurs** ne l'est pas :
le domaine ne connaît pas `@Transactional`. Quand un état à moitié écrit serait faux, injecter `TransactionPort` :

```java
public Transfer transfer(UUID from, UUID to, BigDecimal amount) {
    return transactions.inTransaction(() -> {
        accounts.save(accounts.get(from).debit(amount));
        accounts.save(accounts.get(to).credit(amount));
        return transfers.save(new Transfer(Uuids.v7(), from, to, amount));
    });   // une exception n'importe où → rien n'est écrit, l'exception est relancée
}
```

- Adaptateur : `SpringTransactionAdapter` (transaction de la base). Un appel imbriqué rejoint la transaction en cours.
- **Seule la base est annulée** : un fichier stocké ou un e-mail envoyé pendant la transaction ne l'est pas.
  Les messages (§8) passent par l'outbox : les publier **dans** la transaction, ils ne partent qu'une fois validée.
- Test unitaire : `InMemoryTransactions` (domaine, `fake/`) compte les transactions validées / annulées.
- Pas besoin pour un CRUD simple (une seule écriture).

## 4. Stockage d'objets : `ObjectStoragePort`

> Outil optionnel : `./hexa feature:add storage`.

**Une seule API pour manipuler des fichiers, où qu'ils soient** : disque local, AWS S3, MinIO, RustFS,
Cloudflare R2, Scaleway… (tout ce qui parle le protocole S3). On l'injecte dans un service :

```java
storage.put("invoices/2026/f-001.pdf", pdfBytes, "application/pdf");    // ou put(key, InputStream, size, type)
Optional<StoredObject> file = storage.get("invoices/2026/f-001.pdf");   // try-with-resources : c'est un flux
Optional<ObjectInfo> info = storage.head(key);                          // taille, type, date — sans le contenu
boolean there = storage.exists(key);
List<ObjectInfo> all = storage.list("invoices/2026/");                  // tout le « dossier », trié par clé
storage.copy(from, to);  storage.move(from, to);  storage.delete(key);  // delete : sans erreur si absent
Optional<URI> url = storage.temporaryUrl(key, Duration.ofMinutes(15));  // lien signé (S3) ; vide en local
```

- **Clé** : chemin relatif `a/b/c.ext` — lettres, chiffres, `.`, `_`, `-` ; aucun segment ne commence par
  `.` (donc ni `..` ni fichier caché) ; pas de `/` initial. Une clé invalide → `IllegalArgumentException`
  (`ObjectKey.validate`). Impossible de sortir du dossier racine ou du bucket.
- **Absent** = `Optional.empty()` (pas d'exception) ; `copy`/`move` d'une source absente → `NotFoundException`.
- **Écriture atomique en local** : fichier temporaire puis renommage — un lecteur ne voit jamais un fichier à moitié écrit.

| Driver | Configuration |
| --- | --- |
| `local` (défaut) | `app.storage.local.root` (défaut `./storage`) |
| `s3` | `app.storage.s3.endpoint` (vide = AWS), `region`, `bucket`, `access-key` / `secret-key` (vides = chaîne AWS par défaut : variables d'env, rôle IAM…), `path-style` (`true` pour MinIO/RustFS), `create-bucket` (dev) |

```yaml
# RustFS / MinIO en local (compose.dev.yaml)
app.storage:
  driver: s3
  s3: { endpoint: http://localhost:9000, bucket: api, access-key: rustfsadmin, secret-key: rustfsadmin, path-style: true, create-bucket: true }
```

Le même jeu de tests (`ObjectStorageContractTest`) tourne contre le disque **et** contre un vrai serveur S3
(RustFS via Testcontainers) : les deux drivers se comportent pareil. Un nouveau driver (Azure Blob, GCS…) =
une classe `implements ObjectStoragePort` + une sous-classe de ce test.

## 5. Upload de fichiers : `FileServicePort`

> Outil optionnel : `./hexa feature:add storage`.

Recevoir un fichier d'un client **en sécurité**, puis le stocker via `ObjectStoragePort` (donc en local ou sur
S3 selon le driver).

| Méthode | Route | Réponse |
| --- | --- | --- |
| POST | `/files` (multipart, champ `file`) | `201` + `Location` + `{"key","url"}` · `422` refusé · `413` trop gros |
| GET | `/files/{key}` | `200` + contenu · `404` |
| DELETE | `/files/{key}` | `204` |

```bash
curl -F "file=@photo.png;type=image/png" http://localhost:8080/files
# {"key":"uploads/3f2a…c1.png","url":"/files/uploads/3f2a…c1.png"}
```

`FileService.upload(UploadedFile, folder)` vérifie, dans l'ordre (chaque refus = **422**) :

1. fichier non vide ;
2. taille ≤ `UploadPolicy.maxBytes` ;
3. type déclaré dans la **liste blanche** de l'`UploadPolicy` (`imagesAndPdf()` : png, jpeg, webp, pdf, 10 Mo) —
   jamais de SVG ni d'HTML (ils peuvent porter du script) ;
4. **le contenu correspond au type déclaré** (`FileSignature` lit les premiers octets : un `.exe` renommé en
   `.png` est refusé).

Puis il stocke sous `<dossier>/<uuid>.<extension>` : le nom envoyé par le client n'est **jamais** utilisé. La
réponse de téléchargement porte le type MIME stocké + `X-Content-Type-Options: nosniff`.

**Dans votre propre fonctionnalité** (photo de profil, pièce jointe) : injecter `FileServicePort` dans le
contrôleur et appeler `upload(file, "avatars")`, ou construire un autre `FileService` avec sa propre politique :

```java
@Bean
FileServicePort avatarFiles(ObjectStoragePort storage) {
    return new FileService(storage, new UploadPolicy(Map.of("image/png", "png", "image/jpeg", "jpg"), 2 * 1024 * 1024));
}
```

⚠️ **Le template n'a pas d'authentification** : protéger `POST /files` et `DELETE /files` avant toute mise en ligne.

## 6. Cache : `CachePort` (façon BentoCache)

> Outil optionnel : `./hexa feature:add cache`.

Un cache **multi-niveaux** inspiré de [BentoCache](https://bentocache.dev) :

```java
Product product = cache.getOrSet("product:" + id, Product.class, Duration.ofMinutes(10),
        () -> products.findById(id).orElseThrow(() -> new NotFoundException("Product", id)));

cache.set("k", value, Duration.ofMinutes(5));   cache.get("k", Product.class);   cache.delete("k");

CachePort users = cache.namespace("users");     // users.clear() ne vide que ce qui est sous « users »
cache.getOrSet(key, Product.class, CacheOptions.ttl(Duration.ofMinutes(1)).withGrace(Duration.ofHours(6)), loader);
```

```mermaid
flowchart LR
    S[Service] --> L1[L1 mémoire<br/>Caffeine, par instance]
    L1 -- absent --> L2[(L2 Redis<br/>partagé)]
    L2 -- absent --> F[factory<br/>base, API…]
    L2 -. bus pub/sub .-> L1b[L1 des autres instances]
```

| Fonction | Ce que ça évite |
| --- | --- |
| **L1 mémoire** (`app.cache.l1-max-size`, défaut 10 000 entrées) | Un aller-retour réseau à chaque lecture |
| **L2 Redis** (driver `redis`) | Que chaque instance recalcule la même valeur |
| **Bus d'invalidation** (Redis pub/sub) | Qu'une instance serve une valeur que l'autre vient de modifier |
| **Anti-ruée** (*stampede protection*) | 100 requêtes simultanées sur une clé absente → **1** seul appel à la base |
| **Période de grâce** (`withGrace`) | Si la base tombe, on sert la dernière valeur connue plutôt qu'une erreur |
| **Espaces de noms** | Vider un groupe de clés (`users`) sans tout vider |

- Valeurs sérialisées en JSON : des records et types simples. Une liste → l'envelopper dans un record.
- Toutes les clés sont préfixées par `app.cache.prefix` (défaut `<nom de l'app>:cache`) : plusieurs services
  peuvent partager un Redis.
- Driver `memory` (défaut) : L1 seul. Driver `redis` : L1 + L2 + bus.

## 7. Verrous : `LockPort`

> Outil optionnel : `./hexa feature:add lock`.

Empêcher deux exécutions simultanées d'une même opération (un job planifié sur 3 instances, un paiement
traité deux fois) :

```java
// Si quelqu'un tient déjà le verrou : on ne fait rien (Optional vide).
locks.tryWithLock("invoice-batch", Duration.ofMinutes(5), () -> generateInvoices());

// Attendre au plus 2 s que le verrou se libère, sinon ConflictException (→ 409).
locks.withLock("payment:" + id, Duration.ofSeconds(30), Duration.ofSeconds(2), () -> pay(id));
```

- **Bail** (*lease*) : le verrou expire seul au bout de cette durée, même si l'instance qui le tient plante.
  Choisir une durée supérieure au temps maximal du travail.
- Libération sûre : on ne libère que **son** verrou (jeton unique) — jamais celui qu'une autre instance a pris
  après l'expiration du nôtre.
- Pas de sondage : un `withLock` en attente est **réveillé dès la libération** (en Redis : notification pub/sub,
  donc aussi quand le verrou est rendu par une autre instance). Si le détenteur plante, l'attente s'arrête au
  plus tard à l'expiration de son bail.
- Driver `memory` (défaut) : limité à une instance. Driver `redis` : partagé (`SET NX PX` + script Lua).

### Tâche planifiée exécutée une seule fois sur N instances

`@Scheduled` est actif (`@EnableScheduling` dans `CommonConfiguration`) : chaque instance déclenche la tâche,
`runOnce` laisse passer la première et ignore les autres.

```java
@Scheduled(cron = "0 0 3 * * *")
void purge() {
    locks.runOnce("job:purge", Duration.ofMinutes(10), service::purgeExpired);
}
```

Le verrou n'est **pas rendu** à la fin : il expire après `hold`, ce qui empêche une instance à l'horloge en retard
de relancer la même échéance. Prendre `hold` plus long que la tâche et plus court que l'intervalle entre deux
déclenchements. Sur plusieurs instances, il faut le driver `redis`.

## 8. Messages : `MessagePublisherPort` et `MessageHandler`

> Outil optionnel : `./hexa feature:add messaging`.

Publier un événement, et y réagir — dans ce service ou dans un autre.

```java
// Publier (dans un service du domaine)
messages.publish("order.placed", new OrderPlaced(order.id(), order.amount()));

// Réagir : un MessageHandler est un port API (comme un contrôleur, il appelle un service).
// Le déclarer en @Bean dans la *Configuration de la fonctionnalité :
@Bean
MessageHandler<OrderPlaced> sendOrderConfirmation(NotificationServicePort notifications) {
    return MessageHandler.of("order.placed", OrderPlaced.class, notifications::confirmOrder);
}
```

- **Sujets** façon RabbitMQ : mots séparés par des points ; dans un handler, `*` = un mot, `#` = zéro ou plus
  (`order.*`, `billing.#`).
- Le message fait l'aller-retour en JSON (records et types simples), au plus 4000 caractères : publier un
  identifiant et l'essentiel, pas un objet entier.

**Outbox.** `publish` ne contacte pas le broker : il écrit le message dans la table `outbox_messages`, **dans la
transaction en cours**. Une transaction annulée ne publie donc rien ; une transaction validée publie toujours,
même si le broker est en panne à ce moment-là. Toutes les `app.messaging.outbox.interval` (défaut `1s`), chaque
instance envoie les messages en attente par le driver, les plus anciens d'abord, puis les efface. Plusieurs
instances se partagent la table sans doublon : chaque message est réservé avant l'envoi.

- Livraison **au moins une fois** : une instance arrêtée entre l'envoi et l'effacement renvoie le message.
  Un handler doit donc supporter un doublon (opération idempotente, ou identifiant déjà traité ignoré).
- L'ordre n'est garanti que dans un même lot d'une même instance.
- Avec RabbitMQ, le message n'est effacé qu'après l'accusé du broker (`publisher-confirm-type: simple`).
  Broker injoignable : l'envoi reprend environ une minute plus tard, sans perte.

| Driver | Comportement |
| --- | --- |
| `memory` (défaut) | Livré par l'outbox aux handlers de ce processus (dans la seconde, pas pendant la requête). Erreur d'un handler : journalisée. Idéal en dev et en test. |
| `rabbitmq` | Exchange *topic* durable `app.messaging.exchange` (défaut `events`). Une file durable par handler : `<groupe>.<sujet>.<nomDuBean>` (groupe = `app.messaging.group`, défaut le nom de l'app). Plusieurs instances du même service se **partagent** la file (chaque message traité une fois) ; un autre service reçoit sa **propre copie**. Exception du handler → message envoyé dans la file `….dlq` (à inspecter ou rejouer depuis la console RabbitMQ). |

## 9. Migrations SQL (Flyway)

Le schéma est défini **uniquement** par les fichiers `launcher/src/main/resources/db/migration/V*.sql`, appliqués
par Flyway au démarrage. Hibernate ne crée rien : il **vérifie** (`ddl-auto: validate`) que les entités
correspondent aux tables, et refuse de démarrer sinon. → [ADR-0005](adr/0005-migrations-flyway.md)

```sql
-- V20261208150000__add_phone_to_users.sql
ALTER TABLE "users" ADD COLUMN "phone" VARCHAR(32);
```

- Nom : `V<yyyyMMddHHmmss>__<description>.sql` (horodatage : pas de collision entre branches).
- **Une migration appliquée ne se modifie jamais** (Flyway détecte le changement de checksum et refuse de
  démarrer) : on en ajoute une nouvelle.
- **Une migration sert sur toutes les bases** : identifiants entre guillemets et en minuscules, types communs
  (`VARCHAR(n)`, `NUMERIC(p, s)`, `DATE`) ou variables `${uuid}`, `${instant}`, `${boolean}`, `${double}`,
  `${bigint}`, `${integer}`, `${text}` (texte long), `${datetime}` (LocalDateTime) que `DatabaseConfiguration` remplace par le type de la base connectée (table complète :
  [db/migration/README.md](../launcher/src/main/resources/db/migration/README.md)).
- Le [générateur](GENERATEUR.md) écrit la migration `CREATE TABLE` de chaque module ; pour les autres :
  `./hexa migration:create add_phone_to_users` crée le fichier vide, correctement horodaté.
- **Index** : `./hexa index:add Post status createdAt` écrit la migration `CREATE INDEX` (plusieurs champs = un
  index composé, dans l'ordre donné : le champ filtré d'abord, le champ trié ensuite). Champs Java ou colonnes,
  `createdAt` / `updatedAt` compris. Les clés étrangères (belongsTo) sont déjà indexées par le générateur ;
  `module:remove` retire aussi les index du module. Un index unique reste à écrire à la main (partiel avec la
  suppression logique : ADR-0009).

```sql
-- V20261208150000__create_invoices.sql
CREATE TABLE "invoices" ("id" ${uuid} PRIMARY KEY, "paid" ${boolean} NOT NULL, "created_at" ${instant});
```

### Changer de base de données

```bash
./hexa db:use postgres     # h2 | postgres | mysql | mariadb | sqlite | oracle | sqlserver
docker compose -f compose.dev.yaml up -d postgres
./hexa dev
```

`db:use` remplace le pilote JDBC et le module Flyway (`launcher/pom.xml`), l'URL de connexion (`application.yaml`,
surchargeable par `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`), le service de dev (`compose.dev.yaml`), et ajoute
`DatabaseSchemaTest` : migrations et entités vérifiées **sur la vraie base** (Testcontainers ; ignoré sans Docker).
Les tests fonctionnels, eux, tournent toujours sur H2 en mémoire (`src/test/resources/config/application.yaml`).

| Base | Pilote | Base locale (compose) | Remarques |
| --- | --- | --- | --- |
| `h2` (défaut) | H2 en mémoire | — | Aucune installation ; données perdues à l'arrêt ; console `/h2-console` |
| `postgres` | `org.postgresql:postgresql` | `postgres:17-alpine` | Index unique partiel possible (`WHERE "deleted_at" IS NULL`) |
| `mysql` | `com.mysql:mysql-connector-j` | `mysql:8.4` | Flyway passe en `ANSI_QUOTES` pour les noms entre guillemets |
| `mariadb` | `org.mariadb.jdbc:mariadb-java-client` | `mariadb:11.4` | Idem MySQL ; UUID natif |
| `sqlite` | `org.xerial:sqlite-jdbc` + dialecte communautaire | — (fichier `<projet>.db`) | Un seul écrivain à la fois ; pour petits volumes |
| `oracle` | `com.oracle.database.jdbc:ojdbc11` | `gvenzl/oracle-free:23-slim-faststart` | Oracle 23ai (BOOLEAN natif) ; image de 6,5 Go, premier démarrage lent |
| `sqlserver` | `com.microsoft.sqlserver:mssql-jdbc` | `mssql/server:2022-latest` | Base `master` en dev : créer une base dédiée en vrai ; image de 2,2 Go |

⚠️ Changer de base ne **migre pas les données** : c'est un changement de configuration, fait tôt dans un projet
(ou avec un vrai outil de migration de données). Une requête SQL native écrite pour une base peut ne pas passer
sur une autre.

## 10. E-mails : `MailPort`

> Outil optionnel : `./hexa feature:add mail` (ajouté aussi par `auth-local`).

```java
mail.send(new Mail("alice@example.com", "Votre commande est partie", "Bonjour…"));
```

| Driver | Comportement |
| --- | --- |
| `memory` (défaut) | Rien ne part : l'e-mail est écrit dans le journal (liens compris) et gardé par `InMemoryMailbox` (les tests le relisent avec `lastTo(email)`). |
| `smtp` | Envoi par `spring.mail.*`, expéditeur `app.mail.from`. En dev : Mailpit (`compose.dev.yaml`), boîte sur http://localhost:8025. |

L'envoi est synchrone : une erreur SMTP remonte à l'appelant (500).

## 11. Authentification et droits

> Outil optionnel : `./hexa feature:add auth-local` ou `auth-keycloak`. Tout est dans [AUTH.md](AUTH.md).
