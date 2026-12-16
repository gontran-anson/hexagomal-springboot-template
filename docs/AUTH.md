# Authentification et droits

> Outil optionnel, deux fournisseurs au choix (ils s'excluent) :
> `./hexa feature:add auth-local` ou `./hexa feature:add auth-keycloak`. → [ADR-0011](adr/0011-authentification.md)

| | `auth-local` | `auth-keycloak` |
| --- | --- | --- |
| Qui vérifie le mot de passe | l'API (BCrypt) | Keycloak |
| Jetons | émis par l'API : JWT signé ou jeton opaque, + jeton de renouvellement | émis par Keycloak, vérifiés par l'API |
| Inscription, mot de passe oublié, double authentification | endpoints `/auth/*`, `/me/*` de l'API | écrans de Keycloak |
| SSO, connexion Google/Microsoft…, fédération LDAP | — | oui (configuration Keycloak) |
| Comptes, profils, rôles | **chez nous** (tables `accounts`, `profiles`, `roles`) | **chez nous**, liés au `sub` du jeton |
| Dépend de | `cache`, `mail` | `cache` |

Changer de fournisseur : `./hexa feature:add auth-keycloak` remplace `auth-local` (et inversement). Comptes,
profils et rôles restent ; les tables propres au fournisseur retiré restent en base (leur migration est gardée).

## Le modèle : compte → profils → rôles

- **Rôle** : un droit élémentaire, `ressource:action` — `post:read`, `post:create`, `post:update`, `post:delete`.
  Fixés par les migrations : chaque module verrouillé par rôle ajoute les siens. L'API les liste (`GET /roles`).
- **Profil** : un groupe de rôles (`admin`, `user`, `editor`…). Créés et modifiés par l'API (`/profiles`).
  `admin` a tous les rôles à l'installation et ne peut pas être supprimé ; `user` est donné aux nouveaux comptes.
- **Compte** : ses profils, plus des rôles **ajoutés** ou **retirés** pour lui seul.
  Droits effectifs = rôles de ses profils + ajoutés − retirés (`GET /accounts/{id}/access`, `GET /me`).

Besoin de « rôles directs », sans profils ? Ne donner aucun profil et passer par les rôles ajoutés : c'est le même
modèle. Les droits effectifs sont en cache (`CachePort`) et recalculés dès qu'un profil ou un compte change.

Garde-fous : le dernier administrateur actif ne peut être ni désactivé, ni supprimé, ni privé du profil `admin`.

Comptes et profils ont une version (verrouillage optimiste, ADR-0013) : `ETag` sur `GET` et `PUT`, `If-Match`
facultatif sur `PUT /accounts/{id}` et `PUT /profiles/{code}` ; deux modifications concurrentes → `409`. Leurs
modifications sont notées dans le journal `change_log` (`@Journaled`) : qui a donné quel droit, et quand. Il se
lit par `GET /changes?entity=profiles&entityId=editor` (rôle `audit:read`, donné au profil `admin`), du plus récent
au plus ancien ; sans `entityId`, toute la table. Leurs réponses portent aussi `createdAt`, `createdBy`, `updatedAt`,
`updatedBy`.

## Protéger un endpoint

Par défaut **tout demande un compte connecté**, sauf `app.auth.public-paths` (`/ping`, `/health`, `/docs`…).
Le droit fin se pose sur la méthode du contrôleur :

```java
@GetMapping
@PreAuthorize("hasAuthority('post:read')")
public PageResponse<PostResponse> listPosts(...)
```

Le compte appelant, dans un contrôleur : `@AuthenticationPrincipal AuthenticatedAccount me` (id, e-mail, rôles,
session). La doc `/docs` l'écrit toute seule : cadenas, réponses 401/403, « Droit requis : `post:read` ».

À la création d'un module, le générateur demande l'accès (ou `--access=`) :

| `--access=` | Effet |
| --- | --- |
| `roles` (défaut) | `@PreAuthorize` par action ; la migration crée `post:read…delete` et les donne au profil `admin` |
| `authenticated` | tout compte connecté |
| `public` | sans jeton : `/posts` et `/posts/**` ajoutés à `app.auth.public-paths` |

Modules générés **avant** l'outil : `feature:add auth-local | auth-keycloak` les verrouille par rôle, comme `roles`
(`@PreAuthorize` sur leurs endpoints et relations, test d'accès, migration `V…__roles_<table>.sql`). Un module à
ouvrir davantage : retirer ses `@PreAuthorize` à la main (et `/posts/**` dans `app.auth.public-paths` s'il est public).

Donner les droits d'un module à un autre profil : `PUT /profiles/{code}` (ou une migration).

| Statut | Quand |
| --- | --- |
| 401 + `WWW-Authenticate: Bearer` | pas de jeton, ou jeton invalide, expiré, révoqué |
| 403 | droit manquant, compte désactivé |
| 429 + `Retry-After` | trop de tentatives (auth locale) |

## Fournisseur local (`auth-local`)

```bash
curl -X POST localhost:8080/auth/register -H 'Content-Type: application/json' \
     -d '{"email":"alice@example.com","password":"correct horse battery"}'   # → 202, e-mail de confirmation
curl -X POST localhost:8080/auth/login -H 'Content-Type: application/json' \
     -d '{"email":"alice@example.com","password":"correct horse battery"}'   # → accessToken, refreshToken
curl localhost:8080/me -H "Authorization: Bearer $ACCESS"
```

| Endpoint | Rôle |
| --- | --- |
| `POST /auth/register` | inscription libre (`registration-enabled`) ; confirmation par e-mail |
| `POST /auth/login` | ouvre une session ; avec double authentification : `totpCode` (ou un code de secours) |
| `POST /auth/refresh` | nouveaux jetons ; le jeton de renouvellement ne sert qu'une fois |
| `POST /auth/logout`, `/auth/logout-all` | ferme cette session, ou toutes |
| `POST /auth/verify-email`, `/auth/resend-verification` | confirmation de l'adresse |
| `POST /auth/forgot-password`, `/auth/reset-password` | mot de passe oublié ; sert aussi à l'invitation |
| `PUT /me/password` | change le mot de passe (ferme les autres sessions) |
| `POST /me/totp`, `/me/totp/confirm`, `/me/totp/disable` | double authentification (TOTP, codes de secours) |
| `GET /me/sessions`, `DELETE /me/sessions/{id}` | appareils connectés |

**Jetons** (`app.auth.token`) :

| | `jwt` (défaut) | `opaque` |
| --- | --- | --- |
| Contenu | signé HS256 (`app.auth.jwt.secret`, le même sur toutes les instances) | aléatoire, sans contenu |
| Vérification | locale, sans appel ; révocation par le cache | lecture du cache |
| Plusieurs instances | cache Redis pour que la révocation soit partagée | cache Redis obligatoire |

Le jeton d'accès vit 15 min ; la session (jeton de renouvellement) 14 jours sans activité, 90 jours au plus.
Chaque renouvellement donne un nouveau jeton de renouvellement ; l'ancien, s'il revient, signale un vol et ferme
toute la session.

**Navigateur : cookies** (`app.auth.cookie.enabled: true`). Les jetons partent en cookies `HttpOnly`,
`SameSite=Strict` (illisibles par le JavaScript de la page) et ne sont plus dans le corps des réponses. Les
requêtes qui modifient (POST, PUT, DELETE) authentifiées par cookie demandent l'en-tête `X-XSRF-TOKEN` égal au
cookie `XSRF-TOKEN` (Angular et axios le font seuls). C'est l'équivalent d'une session classique, sans état côté serveur.

**Robustesse, déjà en place**

- Mots de passe BCrypt (12 tours), 12 caractères minimum, 72 octets maximum ; jetons et liens stockés hachés (SHA-256).
- Les réponses ne révèlent jamais si une adresse a un compte (inscription, mot de passe oublié, connexion à temps constant).
- 5 échecs → compte bloqué 15 min ; 20 requêtes par minute et par adresse IP sur chaque action `/auth/*` ;
  un e-mail par minute et par compte au plus.
- Codes TOTP : ± 30 s de décalage toléré, un code ne sert qu'une fois ; 10 codes de secours à usage unique.
- Compte désactivé ou supprimé : ses sessions sont fermées aussitôt. Mot de passe changé : e-mail de prévenance.
- Compte créé par un administrateur (`POST /accounts`) : e-mail d'invitation (lien valable 7 jours).
- Au démarrage, le compte `app.auth.admin.email` est créé avec `app.auth.local.admin-password`
  (vide : mot de passe aléatoire, écrit une fois dans le journal).

Les liens des e-mails pointent vers le front : `app.auth.local.verify-email-link` et `reset-password-link`
(`{token}` remplacé). Derrière un proxy : `server.forward-headers-strategy: framework`, pour que la limite par IP
voie l'adresse du client.

## Fournisseur Keycloak (`auth-keycloak`)

```bash
docker compose -f compose.dev.yaml up -d keycloak    # realm « app » (keycloak/realm-dev.json), console :8180/admin
TOKEN=$(curl -s -d grant_type=password -d client_id=web -d username=admin@example.com -d password=admin \
        localhost:8180/realms/app/protocol/openid-connect/token | jq -r .access_token)   # dev seulement
curl localhost:8080/me -H "Authorization: Bearer $TOKEN"
```

Le front se connecte chez Keycloak (client public `web`, code + PKCE) et envoie le jeton à l'API.

**Vérification d'un jeton** : signature, émetteur, expiration et audience (`aud` = `api`) localement, avec les clés
publiques du realm ; puis **introspection** (`app.auth.keycloak.introspect`) : Keycloak confirme que la session
n'est pas fermée. La réponse est gardée en cache (mémoire, ou Redis partagé) jusqu'à
min(expiration du jeton, `introspection-cache-ttl`) : un aller-retour par jeton, pas par requête. Keycloak
injoignable : jeton refusé.

**Lien jeton → compte** : par le `sub` du jeton (`accounts.external_id`). À la 1re requête d'un inconnu, son
compte est créé (profils `app.auth.default-profiles`) ; un compte créé avant (par un admin, ou l'administrateur
de démarrage) est lié par son e-mail **vérifié** — jamais par un e-mail non vérifié. E-mail ou nom changés chez
Keycloak : suivis.

**Comptes créés par l'API** (`POST /accounts`) : l'utilisateur est créé dans Keycloak (API d'administration,
compte de service du client `api` : rôles `manage-users`, `view-users`), qui lui envoie l'e-mail « vérifier
l'adresse, choisir un mot de passe » (SMTP du realm). Désactiver ou supprimer un compte le désactive dans Keycloak et
ferme ses sessions.

Production : un realm à vous, `client-secret` par variable d'environnement (`KEYCLOAK_CLIENT_SECRET`), et retirer
`directAccessGrantsEnabled` du client `web` (connexion par mot de passe directe, utile au seul développement).

## Tests

Les tests fonctionnels envoient le jeton de l'administrateur à chaque requête (`FunctionalTest.request`). Pour
changer : `anonymous()` (sans jeton), `as(token)`, `TestAuthentication.userToken(this, email)` (un compte au profil
`user`). Avec Keycloak, aucun Keycloak ne tourne pendant ces tests : `KeycloakTestDoubles` accepte
`test:<email>` ; le vrai Keycloak est testé par `KeycloakTest` (Docker).

## Pas encore là

OIDC générique (autre fournisseur que Keycloak) et serveur OAuth2/SSO maison.

Retirer l'outil : retirer d'abord les `@PreAuthorize` des modules (sinon ils ne compilent plus) ; les migrations
de l'outil restent.
