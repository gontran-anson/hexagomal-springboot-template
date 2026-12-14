# Architecture

> Lecture : 10 minutes. Objectif : qu'un nouvel arrivant sache **où mettre chaque ligne de code** et **pourquoi**.

## 1. L'idée en une phrase

Le **métier** (le domaine) est au centre et ne dépend de **rien**. On n'y entre que par des **ports**, et il ne
sort vers l'extérieur que par des **ports** :

- **port API** (`port/api/`) — ce que le **contrôleur** utilise pour appeler le domaine ;
- **port SPI** (`port/spi/`) — ce que le **domaine** utilise pour joindre l'extérieur (base de données,
  fichiers, cache, file de messages, service tiers…) ;
- **adaptateur** — la classe technique (dans `infrastructure`) qui **implémente** un port SPI avec une
  technologie : JPA, disque local, S3, Redis, RabbitMQ…

```mermaid
flowchart LR
    client([Client HTTP]) --> C

    subgraph application [application · REST]
        C[Controller]
    end

    subgraph domain [domain · Java pur]
        API{{port API<br/>interface}}
        S[Service] --> M[Modèle]
        S --> SPI{{port SPI<br/>interface}}
    end

    subgraph infrastructure [infrastructure]
        A[Adaptateur]
    end

    C -->|appelle| API
    S -.->|implémente| API
    A -.->|implémente| SPI
    A --> ext[(Base, disque, S3,<br/>Redis, RabbitMQ…)]
```

**La règle d'or : les dépendances pointent toujours vers le domaine.** Le domaine déclare ce dont il a besoin
(un port SPI, c.-à-d. une interface) ; l'infrastructure le fournit (un adaptateur qui implémente l'interface).
C'est l'**inversion de dépendance** : `FileService` appelle `ObjectStoragePort.put(...)` sans savoir si les
octets partent sur le disque local ou dans un bucket S3.

Ce que l'on y gagne :

- **Tester le métier en millisecondes**, sans Spring ni base (voir [TESTS.md](TESTS.md)).
- **Changer de technologie** (disque → S3, mémoire → Redis, PostgreSQL → autre) sans toucher au métier :
  souvent une seule ligne de configuration ([OUTILS.md](OUTILS.md)).
- **Lire le métier** sans le bruit technique : le domaine ne contient que des règles.

## 2. Les quatre modules Maven

| Module | Rôle | Dépend de | Contient |
| --- | --- | --- | --- |
| `domain` | Le cœur métier | **rien** (JDK seulement) | `model/`, `port/api/`, `port/spi/`, `service/`, `exception/` |
| `application` | Entrée HTTP : ce qui **appelle** le domaine | `domain`, Spring Web | `controller/` |
| `infrastructure` | Les adaptateurs : ce que le domaine **appelle** | `domain`, Spring Data, Redis, RabbitMQ, S3… | `adapter/` |
| `launcher` | Assemble le tout et démarre | les trois | `ApiApplication`, `*Configuration`, migrations, tests fonctionnels |

```mermaid
flowchart BT
    application --> domain
    infrastructure --> domain
    launcher --> application
    launcher --> infrastructure
    launcher --> domain
```

**Pourquoi des modules Maven plutôt que de simples packages ?** Parce que le compilateur fait respecter
l'architecture : `domain/pom.xml` n'a aucune dépendance, donc un `import org.springframework…` dans le domaine
**ne compile pas**. `application` ne peut pas importer une classe d'`infrastructure` : elle n'est pas sur son
classpath. Une règle que le compilateur vérifie ne s'oublie pas en revue de code. → [ADR-0001](adr/0001-hexagonal-multi-module.md)

## 3. Rangement par fonctionnalité

Dans chaque module, on range **par fonctionnalité métier**, puis par rôle. Une fonctionnalité (ex. `common`,
`order`, `payment`) se retrouve dans le même package racine `com.dev.api.<fonctionnalité>` sur les quatre modules :

```
domain/         common/model/       HealthReport, Uptime, Page, PageQuery, UploadedFile, ObjectInfo…  ← données (records)
                common/port/api/    MonitoringServicePort                                              ← appelés par les contrôleurs
                common/port/spi/    HealthProbePort, CrudPersistencePort, TransactionPort              ← appelés par le domaine
                common/service/     MonitoringService                                                  ← implémentent les ports API
                common/exception/   NotFoundException, ConflictException, BusinessRuleException
application/    common/controller/  MonitoringController                                               ← 1 contrôleur par ressource
                                    ApiExceptionHandler, PageResponse                                  ← communs à toute l'API
infrastructure/ common/adapter/     persistence/  JpaCrudAdapter, AuditableEntity, SpringTransactionAdapter ← implémentent les ports SPI
features/       storage/ cache/ lock/ messaging/ redis/   outils optionnels, même arborescence    ← ./hexa feature:add
                db-h2/ db-postgres/ db-mysql/ …           une base par dossier                   ← ./hexa db:use
launcher/       ApiApplication.java, common/CommonConfiguration.java, common/DatabaseConfiguration.java                                   ← câble les services
                common/OpenApiConfiguration.java                                                       ← doc d'API (/docs)
                resources/db/migration/V*.sql                                                          ← le schéma SQL (Flyway)
```

Un module métier généré (`User`) suit exactement la même forme sous `com/dev/api/user/…` — voir
[GENERATEUR.md](GENERATEUR.md#ce-qui-est-généré). Les outils de `common` sont décrits dans [OUTILS.md](OUTILS.md).

Pour comprendre ou supprimer une fonctionnalité, on cherche un seul nom de package.

## 4. Les briques, une par une

### Modèle — `domain/…/model/`

Les données et règles métier. Des `record` Java immuables, avec leurs règles au plus près des données
(ex. `HealthReport.of(...)` calcule le statut global : `UP` seulement si toutes les sondes sont `UP`).
Aucune annotation : ni `@Entity`, ni `@JsonProperty`, ni Lombok.

### Exception métier — `domain/…/exception/`

`NotFoundException`, `ConflictException`, `BusinessRuleException` (filles de `DomainException`). Le domaine les
lève ; `ApiExceptionHandler` les traduit en 404 / 409 / 422. → [OUTILS.md §1](OUTILS.md#1-erreurs--exceptions-métier-et-controller-advice), [ADR-0004](adr/0004-erreurs-problem-detail.md)

### Port API — `domain/…/port/api/`

**Ce que le contrôleur peut demander au domaine.** Une interface **par ressource** (`UserServicePort` :
`create`, `get`, `list`, `update`, `delete`, puis les opérations métier propres : `cancel`, `archive`…).
Les données d'entrée sont des records imbriqués (`UserServicePort.Command`). → [ADR-0006](adr/0006-ports-api-et-spi.md)

`MessageHandler<T>` est aussi un port API : un message reçu (RabbitMQ…) est une autre façon d'entrer dans le
domaine, comme une requête HTTP ([OUTILS.md §7](OUTILS.md#8-messages--messagepublisherport-et-messagehandler)).

### Service — `domain/…/service/`

L'implémentation d'un port API : **la logique métier**. Classe `final`, dépendances (des ports SPI) reçues par
le constructeur, aucune annotation.

```java
public final class OrderService implements OrderServicePort {
    private final OrderPersistencePort orders;          // ports SPI reçus par le constructeur
    private final MessagePublisherPort messages;

    public OrderService(OrderPersistencePort orders, MessagePublisherPort messages) { … }

    @Override
    public Order cancel(UUID id) {
        Order order = orders.findById(id).orElseThrow(() -> new NotFoundException("Order", id));
        Order cancelled = order.cancel();               // la règle est dans le modèle
        orders.save(cancelled);
        messages.publish("order.cancelled", new OrderCancelled(id));
        return cancelled;
    }
}
```

Ce qu'un service ne lit pas lui-même : l'heure (`Clock` injectée), l'aléatoire, l'environnement. C'est ce qui le
rend testable de façon déterministe (voir `MonitoringService`).

### Port SPI — `domain/…/port/spi/`

**Ce que le domaine demande à l'extérieur**, dans le langage du métier (`OrderPersistencePort.save(order)`),
jamais dans celui de la technique (`JpaRepository`, `ResultSet`, `S3Client`). `common` en fournit des
génériques prêts à l'emploi : persistance (`CrudPersistencePort`), sondes (`HealthProbePort`), et, une fois
l'outil ajouté (`./hexa feature:add`), fichiers (`ObjectStoragePort`), cache (`CachePort`), verrous (`LockPort`),
messages (`MessagePublisherPort`).

### Contrôleur — `application/…/controller/`

**Un contrôleur par ressource, une méthode par endpoint.** Il ne dépend que de ports API. → [ADR-0003](adr/0003-controleurs-par-ressource.md)

```java
@RestController
@RequestMapping("/users")
public class UserController {
    private final UserServicePort users;

    @PostMapping
    public ResponseEntity<UserResponse> createUser(@Valid @RequestBody UserRequest request) { … users.create(…) … }

    @GetMapping("/{id}")
    public UserResponse getUser(@PathVariable UUID id) { return UserResponse.from(users.get(id)); }
}
```

Chaque méthode a un seul travail : traduire HTTP ⇄ domaine.

1. Lire et **valider** la requête (`@Valid` sur un record `Request`).
2. Appeler **une** méthode d'un port API.
3. Traduire le résultat en réponse HTTP (statut, en-têtes, record `Response`).

Règles de nommage (elles alimentent la spec OpenAPI) :

- **méthode = verbe + ressource** (`createUser`, `listUsers`, `uploadFile`) : c'est l'operationId, unique dans toute l'API ;
- **DTO au nom unique dans toute l'API** (`UserRequest`, `HealthResponse`, jamais un simple `Response`) :
  springdoc nomme les schémas par le nom simple de la classe.

Pas de logique métier dans un contrôleur : `ping()` répond `pong` tout seul, mais `health()` demande au domaine.

**La Javadoc d'un contrôleur est la documentation publique de l'API** (page `/docs`) : 1re phrase = titre de
l'opération, `@param`, `@return`, et chaque erreur métier déclarée (`throws NotFoundException`) et décrite
(`@throws`). → [API-DOC.md](API-DOC.md), [ADR-0008](adr/0008-doc-api-par-la-javadoc.md)

**Suppression logique** : `delete` remplit `deleted_at`, la ligne reste et les lectures JPA l'ignorent.
→ [OUTILS.md §3](OUTILS.md#3-crud--crudpersistenceport-et-jpacrudadapter), [ADR-0009](adr/0009-suppression-logique.md)

**Relations par identifiants** : un modèle référence un autre par son `xxxId`, jamais par objet. Les relations
(hasMany, belongsToMany…) se chargent en lot par les ports API et s'assemblent dans la réponse (`?include=`), ou
se lisent en sous-ressource ; une suppression applique les règles des relations par `DeletionRulesPort`.
→ [GENERATEUR.md › Relations](GENERATEUR.md#relations-entre-modèles), [ADR-0012](adr/0012-relations-entre-modeles.md)

### Adaptateur — `infrastructure/…/adapter/`

Implémente un port SPI avec une technologie : JPA, disque, S3, Redis, RabbitMQ, client HTTP… C'est le seul
endroit avec `@Entity`, les repositories Spring Data, les clients techniques, les conversions entité ⇄ modèle.
Pour la persistance, partir de `JpaCrudAdapter` ([OUTILS.md §3](OUTILS.md#3-crud--crudpersistenceport-et-jpacrudadapter)).

**L'entité JPA n'est pas le modèle.** L'adaptateur convertit l'une en l'autre ; l'entité ne sort jamais de
`infrastructure`.

**Le schéma SQL n'est pas déduit des entités** : il est écrit dans des migrations Flyway
(`launcher/src/main/resources/db/migration/`), et Hibernate vérifie au démarrage que les entités y
correspondent. → [ADR-0005](adr/0005-migrations-flyway.md)

Quand plusieurs technologies sont possibles (disque ou S3, mémoire ou Redis…), l'adaptateur actif est choisi
par une propriété `app.<outil>.driver`. → [ADR-0007](adr/0007-outils-a-drivers.md)

### Configuration — `launcher/…/<Fonctionnalité>Configuration`

Le seul endroit où le domaine rencontre Spring : chaque service y est déclaré en `@Bean`, typé par son port API,
avec les ports SPI dont il a besoin. Une classe de configuration par fonctionnalité.

```java
@Configuration
public class CommonConfiguration {
    @Bean
    MonitoringServicePort monitoringService(List<HealthProbePort> probes) {   // Spring injecte toutes les sondes
        return new MonitoringService(probes, Duration.ofSeconds(3), jvmStart, Clock.systemUTC());
    }
}
```

## 5. Le trajet d'une requête : `GET /health`

```mermaid
sequenceDiagram
    participant Client
    participant C as MonitoringController<br/>(application)
    participant S as MonitoringService<br/>(domain, port API)
    participant P as HealthProbePort<br/>(port SPI)
    participant DB as DatabaseHealthProbe<br/>(infrastructure)

    Client->>C: GET /health
    C->>S: checkHealth()
    S->>P: check() — en parallèle, borné à 3 s
    P->>DB: (implémentation)
    DB-->>S: OK / exception
    S-->>C: HealthReport (UP|DOWN + détail)
    C-->>Client: 200 ou 503, Cache-Control: no-store
```

Chaque driver actif ajoute sa sonde (`redis`, `rabbitmq`, `storage`) : rien d'autre à modifier. Ajouter une
sonde à la main = **une classe** `implements HealthProbePort` annotée `@Component` dans `infrastructure`.
C'est exactement ce que démontre le test `HealthDownTest`.

## 6. Les règles (vérifiées automatiquement)

| Règle | Vérifiée par |
| --- | --- |
| Le domaine ne dépend que du JDK | Maven (`domain/pom.xml` vide) **+** `ArchitectureTest` |
| `application` et `infrastructure` ne se voient pas | Maven (aucune dépendance entre eux) |
| Le domaine ne connaît ni contrôleurs ni adaptateurs | `ArchitectureTest` |
| Les ports (`port/api`, `port/spi`) sont des interfaces | `ArchitectureTest` |
| Un contrôleur ne dépend que de ports API (jamais d'un service, d'un port SPI ou d'un adaptateur) | `ArchitectureTest` |
| Un service implémente un port API | `ArchitectureTest` |
| Un adaptateur n'appelle ni service ni contrôleur | `ArchitectureTest` |

`ArchitectureTest` ([launcher/src/test/java/com/dev/api/architecture/](../launcher/src/test/java/com/dev/api/architecture/ArchitectureTest.java))
tourne avec `./mvnw verify`. **S'il casse, on corrige le code, pas la règle** — ou on écrit un ADR qui la change.

## Ajouter une fonctionnalité

### Le cas courant : un modèle avec son CRUD → le générateur

```bash
./hexa module:create Order customer:String amount:BigDecimal
./mvnw verify
```

14 fichiers sont créés dans les 4 modules (modèle, port API + service, port SPI + adaptateur JPA, contrôleur,
configuration, migration SQL, tests unitaires et fonctionnel), tous conformes aux règles ci-dessus.
Les relations (`author:User`) et la suppression d'un module (`--remove`) sont prises en charge.
On ajoute ensuite les règles métier dans le code généré. → [GENERATEUR.md](GENERATEUR.md)

### Le cas général : à la main, de l'intérieur vers l'extérieur

Pour une opération qui n'est pas un CRUD (« annuler une commande », « envoyer une facture »), on écrit le
métier d'abord, la technique ensuite. Exemple : annuler une commande.

1. **Modèle / règle** — `domain/…/order/model/Order.java` : la règle (`cancel()` refuse une commande déjà
   expédiée → `throw new BusinessRuleException("order already shipped")`).
2. **Port API** — une méthode `Order cancel(UUID id)` dans `OrderServicePort`.
3. **Service** — son implémentation dans `OrderService` **+ son test unitaire** dans `domain/src/test/…`, avec
   des fakes (`InMemoryCrudPersistence`, `InMemoryObjectStorage`…), sans mock.
4. **Port SPI** — seulement si le service a besoin de quelque chose de **nouveau** dehors : une méthode sur
   `OrderPersistencePort`, ou un nouveau port. Les outils de `common` (`CachePort`, `LockPort`,
   `MessagePublisherPort`, `ObjectStoragePort`) s'injectent directement une fois ajoutés (`./hexa feature:add`).
5. **Adaptateur** — `infrastructure/…/order/adapter/`, seulement pour un port SPI nouveau ou modifié.
   Nouvelle table ou colonne → **une nouvelle migration** `V<yyyyMMddHHmmss>__<description>.sql`.
6. **Câblage** — si le constructeur du service a changé, adapter le `@Bean` dans `OrderConfiguration`.
7. **Contrôleur** — une méthode de plus dans `OrderController` (même ressource) :

   ```java
   @PostMapping("/{id}/cancel")
   public OrderResponse cancelOrder(@PathVariable UUID id) {
       return OrderResponse.from(orders.cancel(id));
   }
   ```

8. **Test fonctionnel** — un `@Test` dans `OrderCrudTest` (ou une classe `CancelOrderTest extends FunctionalTest`) ;
   `OrderCrudTest.createOne(this)` fournit une commande existante.
9. `./mvnw verify` : tests unitaires, fonctionnels **et** règles d'architecture.

Les erreurs (404, 409, 422, 400) n'ont rien à coder : il suffit de lever la bonne exception métier.
→ [OUTILS.md §1](OUTILS.md#1-erreurs--exceptions-métier-et-controller-advice)
