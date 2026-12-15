Bienvenue dans la documentation de l'API. Chaque opération ci-contre peut être **essayée directement** depuis
cette page (bouton *Test Request*) et donne des exemples prêts à copier (curl, JavaScript, Python, Java…).

> Cette page est générée à partir du code. Elle est donc toujours à jour avec la version déployée.

## Démarrage rapide

```bash
# Le service répond-il ?
curl http://localhost:8080/ping
# → {"message":"pong"}

# Ses dépendances (base de données…) répondent-elles ?
curl -i http://localhost:8080/health
```

<!-- hexa:anchor quickstart -->

## Conventions

| Sujet | Règle |
| --- | --- |
| Format | JSON en UTF-8 (`Content-Type: application/json`) |
| Identifiants | UUID, attribués par le serveur (ex. `3f2a9c1e-8b7d-4e21-9a55-0c6f1d2b7e10`) |
| Dates et heures | ISO-8601 en UTC (`2026-01-31T10:00:00Z`) ; dates seules en `2026-01-31` |
| Durées | ISO-8601 (`PT1H30M` = 1 h 30) |
| Montants | Nombres décimaux JSON (`9.99`), jamais de flottant arrondi côté serveur |
| Création | `POST` → `201 Created`, URL de la ressource dans l'en-tête `Location` |
| Historique | Chaque ressource porte `createdAt` / `updatedAt` et l'identifiant du compte auteur, `createdBy` / `updatedBy` |
| Modification | `PUT` = remplacement **complet** : tous les champs obligatoires sont renvoyés. Envoyer `If-Match` avec l'`ETag` lu (`GET`) : si la ressource a changé entre-temps → `409`, relire puis réessayer |
| Modification partielle | `PATCH` ([JSON Merge Patch](https://www.rfc-editor.org/rfc/rfc7396)) : seuls les champs envoyés changent, `null` efface un champ facultatif, champ inconnu → `400`. `If-Match` comme pour `PUT` |
| Réessayer sans doublon | `POST` et `PATCH` acceptent `Idempotency-Key` (une valeur unique par opération, ex. un UUID, 255 caractères au plus). Renvoyée avec la même requête dans les 24 h : la réponse de la première est rejouée (en-tête `Idempotent-Replayed: true`), sans nouvelle exécution. Même clé avec un autre corps → `422` ; pendant que la première est en cours → `409`. Après une erreur, la même clé réessaie vraiment |
| Suppression | `DELETE` → `204 No Content`. La ressource disparaît de l'API ; les données qui la citaient gardent son identifiant, mais on ne peut plus la citer à nouveau (`422`). Selon la relation, ce qui en dépend est supprimé aussi, ou la suppression est refusée (`409`) tant qu'il en reste |
| Champs obligatoires | Marqués *required* dans chaque schéma ; absents ou vides → `400` |
| Relations | Absentes par défaut : `?include=author,comments.author` les ajoute à la réponse (3 niveaux au plus, nom inconnu → `400`). Chaque relation a aussi sa sous-ressource paginée (`GET /users/{id}/posts`) |

## Pagination

Toutes les listes sont paginées :

```http
GET /users?page=0&size=20
```

| Paramètre | Défaut | Règle |
| --- | --- | --- |
| `page` | `0` | Numéro de page, à partir de 0 |
| `size` | `20` | Taille de page, de 1 à 100 (une valeur hors bornes est ramenée dans les bornes) |

Tri et filtres, facultatifs (chaque liste documente les siens) :

```http
GET /users?sort=-createdAt,email&age=30,31&createdAtFrom=2026-01-01T00:00:00Z
```

| Paramètre | Règle |
| --- | --- |
| `sort` | Champs séparés par des virgules, `-` devant pour décroissant. Sans `sort` : du plus ancien au plus récent. Champ inconnu → `400` |
| `<champ>` | Égal à l'une des valeurs (séparées par des virgules) |
| `<champ>From` / `<champ>To` | Bornes incluses (nombres, dates : `2026-01-31`, instants : `2026-01-31T10:00:00Z`) |
| `q` | Recherche : texte contenu dans l'un des champs texte, sans tenir compte de la casse (chaque liste dit lesquels) |

Les filtres se combinent (ET).

```json
{
  "items": [ … ],
  "page": 0,
  "size": 20,
  "totalElements": 134,
  "totalPages": 7
}
```

Les éléments sont rendus du plus ancien au plus récent, dans un ordre stable d'une page à l'autre.

## Erreurs

Toutes les erreurs ont le même format, [RFC 9457 *Problem Details*](https://www.rfc-editor.org/rfc/rfc9457)
(`Content-Type: application/problem+json`, schéma `ProblemDetail`) :

```json
{
  "type": "about:blank",
  "title": "Not Found",
  "status": 404,
  "detail": "User 3f2a9c1e-8b7d-4e21-9a55-0c6f1d2b7e10 not found",
  "instance": "/users/3f2a9c1e-8b7d-4e21-9a55-0c6f1d2b7e10"
}
```

| Statut | Signification | Que faire |
| --- | --- | --- |
| `400` | Requête mal formée : champ manquant, mauvais type, JSON illisible. Détail par champ dans `errors`. | Corriger la requête |
| `404` | La ressource n'existe pas (ou plus) | Vérifier l'identifiant |
| `409` | Conflit avec l'état actuel : doublon, opération déjà en cours | Relire l'état, puis réessayer ou renoncer |
| `413` | Corps ou fichier trop gros | Réduire la taille |
| `429` | Trop de requêtes en une minute (en-têtes `RateLimit-Limit` et `RateLimit-Remaining` sur chaque réponse) | Attendre `Retry-After` secondes |
| `422` | Requête valide, mais refusée par une règle métier (`detail` explique laquelle) | Ne pas réessayer telle quelle |
| `500` | Erreur inattendue côté serveur. Le détail n'est jamais exposé ; il est dans les journaux. | Réessayer plus tard, signaler si persistant |
| `503` | Le service ou l'une de ses dépendances est indisponible (`/health`) | Réessayer plus tard |

Chaque opération liste les erreurs qu'elle peut rendre, avec un exemple.

```json
// 400 — validation
{
  "type": "about:blank",
  "title": "Bad Request",
  "status": 400,
  "detail": "Validation failed",
  "instance": "/users",
  "errors": { "email": "must not be blank", "age": "must not be null" }
}
```

## Surveillance

| Route | Pour | Comportement |
| --- | --- | --- |
| `GET /ping` | Sonde de *liveness* | Répond tant que le processus vit, sans toucher aux dépendances |
| `GET /health` | Sonde de *readiness* | `200` si toutes les dépendances répondent, `503` sinon, avec le détail |
| `GET /uptime` | Monitoring | Heure de démarrage et durée de fonctionnement |

## Sécurité

⚠️ Cette version n'impose **aucune authentification**. Elle ne doit pas être exposée telle quelle sur Internet.
