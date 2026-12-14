# Stratégie de test

Tout se lance avec `./mvnw verify`. Un module = ses propres tests ; on teste chaque brique **là où elle vit**,
avec le moins d'outillage possible.

| Niveau | Où | Outils | Ce qu'on vérifie | Exemple |
| --- | --- | --- | --- | --- |
| **Unitaire (domaine)** | `domain/src/test` | JUnit 5 + AssertJ. **Pas de Spring, pas de Mockito.** | Les règles métier des services et du modèle | `MonitoringServiceTest`, `FileServiceTest`, `ObjectKeyTest` |
| **Adaptateur sortant** | `infrastructure/src/test` | JUnit + la vraie techno (H2, disque `@TempDir`, Redis / RabbitMQ / RustFS via Testcontainers) | Que l'adaptateur parle correctement à sa technologie | `ObjectStorageContractTest`, `RedisTieredCacheTest`, `RabbitMessagingTest` |
| **Adaptateur entrant** | `application/src/test` | MockMvc autonome (sans démarrer Spring Boot) | Un contrat HTTP transverse | `ApiExceptionHandlerTest` |
| **Fonctionnel** | `launcher/src/test` | `@SpringBootTest` sur port aléatoire + `java.net.http.HttpClient` | Le comportement de bout en bout, vu par un client HTTP | `CommonEndpointsTest`, `HealthDownTest`, `FilesTest`, `ApiDocumentationTest` |
| **Architecture** | `launcher/src/test/…/architecture` | ArchUnit | Les règles de dépendance de l'hexagone | `ArchitectureTest` |

Le [générateur](GENERATEUR.md) produit pour chaque module un test unitaire (`XxxServiceTest`) et un test
fonctionnel (`XxxCrudTest` : cycle de vie complet avec ligne conservée après suppression, 400, 404, et 422 s'il a
des références).
Le générateur lui-même est vérifié par `./hexa generator:verify` (sur une copie jetable du projet).
Les tests d'un outil optionnel (`FileServiceTest`, `RedisTieredCacheTest`…) arrivent avec lui (`./hexa feature:add`) ;
`./hexa features:verify` installe tous les outils et toutes les bases dans une copie jetable et joue les tests.

**Base de données** : les tests fonctionnels tournent **toujours sur H2** en mémoire, avec les outils en mémoire
(`launcher/src/test/resources/config/application.yaml`, prioritaire sur la configuration de l'application) : pas
besoin de Docker ni d'un service pour `./hexa test`. Avec une autre base (`./hexa db:use postgres`…),
`DatabaseSchemaTest` démarre l'application sur la vraie base (Testcontainers) : toutes les migrations jouées, chaque
entité validée. Sans Docker, il est ignoré.

## Unitaire : le domaine se teste sans framework

Les ports sont des interfaces : on les remplace par des **fakes** écrits à la main (lambda, classe anonyme,
`HashMap`), pas par des mocks. Un fake se lit comme du code normal et ne casse pas quand on renomme une méthode
interne.

```java
HealthProbePort failing = new HealthProbePort() {
    public String name() { return "cache"; }
    public void check() { throw new IllegalStateException("connection refused"); }
};
var service = new MonitoringService(List.of(failing), Duration.ofMillis(200), startedAt, clock);
assertThat(service.checkHealth().status()).isEqualTo(Status.DOWN);
```

Des fakes réutilisables sont fournis dans `domain/src/test/…/common/fake/` :

- `InMemoryCrudPersistence<T, ID>` — un `CrudPersistencePort` en mémoire :
  `class InMemoryUserPersistence extends InMemoryCrudPersistence<User, UUID> implements UserPersistencePort` ;
- `InMemoryObjectStorage` — un `ObjectStoragePort` en mémoire (son champ `objects` est inspectable) ;
- `InMemoryTransactions` — un `TransactionPort` qui compte les transactions validées / annulées.

Pour `CachePort`, `LockPort` et `MessagePublisherPort`, les drivers mémoire d'`infrastructure` existent, mais le
domaine ne les voit pas : écrire un fake d'une ligne (lambda pour `MessagePublisherPort`, `ConcurrentHashMap`
pour le cache) dans le test.

Le temps aussi est une dépendance : `MonitoringService` reçoit une `Clock`, le test lui passe `Clock.fixed(...)`.
**Un test qui dépend de l'heure réelle ou de `Thread.sleep` pour son résultat est un test instable.**

Si un service devient pénible à tester unitairement, c'est un signal de conception (trop de ports, logique
technique qui a fui dans le domaine), pas un besoin de mock.

## Adaptateur : contre la vraie technologie

Mocker JDBC, S3 ou Redis ne prouve rien : on testerait le mock. On teste l'adaptateur contre la vraie
technologie — H2, un dossier `@TempDir`, et pour Redis, RabbitMQ et S3 un vrai serveur lancé par
[Testcontainers](https://testcontainers.com/) (`@Testcontainers(disabledWithoutDocker = true)` : sans Docker,
ces tests sont **ignorés**, pas en échec).

Quand un port a plusieurs drivers, un **test de contrat** abstrait décrit le comportement attendu, et chaque
driver en hérite : `ObjectStorageContractTest` → `LocalObjectStorageTest`, `S3ObjectStorageTest` ;
`LockContractTest` → `InMemoryLockTest`, `RedisLockTest`. Ajouter un driver = ajouter une sous-classe.

Le temps se contrôle avec `MutableClock` (`infrastructure/src/test/…/support/`) : on avance l'horloge au lieu
d'attendre (expiration du cache, bail d'un verrou).

## Fonctionnel : comme un client

`FunctionalTest` démarre **toute** l'application (les quatre modules réellement câblés) sur un port aléatoire.
Chaque test appelle l'API en HTTP et vérifie statut, en-têtes, corps JSON :

```java
class CommonEndpointsTest extends FunctionalTest {
    @Test
    void ping_answers_pong() throws Exception {
        Reply reply = get("/ping");
        assertThat(reply.status()).isEqualTo(200);
        assertThat(reply.body().get("message").asString()).isEqualTo("pong");
    }
}
```

Helpers : `get(path)`, `send("POST", path, json)`, `send(request(path)…)` pour tout le reste (multipart…),
`json(text)`. Chaque `Reply` expose `status()`, `body()` (JSON parsé, ou `null`) et `raw()` (en-têtes, corps brut).

Avec l'outil d'authentification, chaque requête part avec le jeton de l'administrateur (tous les droits).
`anonymous()` envoie les suivantes sans jeton, `as(token)` avec un autre ;
`TestAuthentication.userToken(this, email)` donne le jeton d'un compte au profil `user` ([AUTH.md](AUTH.md#tests)).

Pour un scénario qui demande un état particulier (une dépendance en panne…), on **ajoute** un bean de test
via une `@TestConfiguration` imbriquée plutôt que de mocker — voir `HealthDownTest`.

Chaque `XxxCrudTest` généré expose `PATH` et `createOne(api)` : un test qui a besoin d'un `User` existant appelle
`UserCrudTest.createOne(this)` (qui crée au passage tout ce que `User` référence).

Le schéma vient des migrations Flyway, et Hibernate le valide au démarrage : une entité sans migration fait
échouer **tous** les tests fonctionnels dès le démarrage du contexte. Lire la première `Caused by` du log.

Tous les tests fonctionnels partagent le même contexte Spring, donc la même base H2 : **ne jamais supposer une
base vide** (asserter `totalElements > 0`, pas `== 1`). Les fichiers envoyés (outil storage) vont dans `launcher/target/test-storage`.

Ces tests sont les plus lents (démarrage du contexte) : ils couvrent les parcours, pas chaque cas limite.
Les cas limites vont dans les tests unitaires.

## Architecture

`ArchitectureTest` rend les règles de [ARCHITECTURE.md §6](ARCHITECTURE.md#6-les-règles-vérifiées-automatiquement)
exécutables. Une nouvelle règle = un champ `@ArchTest` de plus.

## Couverture et hygiène, vérifiées par `./mvnw verify`

- **Couverture du domaine** : ses propres tests (sans Spring) doivent couvrir au moins 70 % de ses lignes, sinon
  le build échoue. Les règles métier vivent là : c'est le seul seuil. Le changer : `coverage.domain.minimum` dans
  le `pom.xml` racine. Rapport : `domain/target/site/jacoco/index.html`.
- **Couverture globale**, tous tests confondus (fonctionnels compris), sans seuil :
  `launcher/target/site/jacoco-aggregate/index.html`. La CI l'affiche à chaque build.
- **Hygiène** (Spotless) : pas d'import inutile, pas d'espace en fin de ligne, une ligne vide finale. Corriger
  d'un coup : `./mvnw spotless:apply`. La mise en forme commune des éditeurs vient de `.editorconfig`.

## Conventions

- Nom des méthodes de test : la phrase du comportement attendu, en `snake_case`
  (`down_when_a_probe_hangs_past_the_timeout`).
- Un test = un comportement. Structure *Arrange / Act / Assert* séparée par des lignes vides.
- Un bug corrigé = d'abord un test qui le reproduit.

## Commandes utiles

```bash
./mvnw verify                                   # tout
./mvnw -pl domain test                          # uniquement le domaine (quelques secondes)
./mvnw -pl launcher -am verify -Dtest=ArchitectureTest -Dsurefire.failIfNoSpecifiedTests=false
```
