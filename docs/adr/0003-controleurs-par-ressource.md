# ADR-0003 — Un contrôleur par ressource, une méthode par endpoint

- Statut : accepté (remplace la version « contrôleurs mono-action » du même jour)
- Date : 2026-12-08

## Contexte

Le projet d'origine (`payment-ms`) avait des contrôleurs multi-actions qui accumulaient du code commenté, des
surcharges mortes et des interfaces CRUD génériques. À l'inverse, la convention « un contrôleur = un endpoint »
de `server-portal` (AdonisJS) se transpose mal en Java : cinq classes, cinq constructeurs et cinq jeux d'imports
pour un simple CRUD, et des noms de méthodes tous identiques (`handle`) qui obligent à bricoler les operationId
OpenAPI.

## Décision

- **Un contrôleur par ressource** : `UserController` porte `POST/GET/PUT/DELETE /users`, `FileController` porte
  `/files`. Le chemin commun est dans `@RequestMapping`.
- **Une méthode = un endpoint = un appel au port API** de la ressource (`UserServicePort`, ADR-0006). La méthode ne contient que la traduction HTTP ⇄ domaine
  (aucune règle métier, aucun try/catch : les erreurs sont gérées par `ApiExceptionHandler`).
- **Nom de méthode = verbe + ressource** (`createUser`, `listUsers`, `uploadFile`). C'est l'operationId OpenAPI
  (springdoc le reprend tel quel) : il doit être **unique dans toute l'API**.
- **Noms de DTO uniques dans toute l'API** (`UserRequest`, `UserResponse`, `HealthResponse`…) : springdoc nomme
  les schémas par le nom simple de la classe, deux `Response` s'écraseraient dans la spec. Un test le vérifie.
- DTO partagés par plusieurs méthodes → fichier dédié dans `controller/` ; propre à une seule → record imbriqué.

## Conséquences

- Un CRUD tient dans un fichier lisible ; le contrôleur dépend d'un seul port API.
- Garde-fou contre le contrôleur fourre-tout : il ne parle que d'**une** ressource. Une action sur une autre
  ressource va dans le contrôleur de celle-ci.
