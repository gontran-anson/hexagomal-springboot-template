# ADR-0004 — Erreurs : exceptions métier dans le domaine, ProblemDetail dans un seul advice

- Statut : accepté
- Date : 2026-12-08

## Contexte

Le projet d'origine traduisait les erreurs au cas par cas (`IllegalArgumentExceptionHandler`), avec des
formats de réponse différents selon l'endpoint. Un client ne pouvait pas traiter les erreurs de façon uniforme.

## Décision

- Le domaine lève des exceptions métier, toutes filles de `DomainException` : `NotFoundException` (404),
  `ConflictException` (409), `BusinessRuleException` (422). Elles ne contiennent aucune notion HTTP.
- Un **seul** `@RestControllerAdvice`, `ApiExceptionHandler`, dans `application`, fait la correspondance
  exception → statut, et hérite de `ResponseEntityExceptionHandler` pour les erreurs Spring MVC.
- Format unique : RFC 9457 `application/problem+json`. Les erreurs de validation ajoutent `errors: {champ: message}`.
- Toute exception non prévue → 500 avec un message générique ; le détail ne part que dans les logs
  (un message d'exception peut contenir une requête SQL, un chemin, un secret).

## Conséquences

- Un client lit `status` et `detail` partout de la même façon.
- Ajouter une erreur métier = une classe + une méthode dans l'advice.
- Les services du domaine restent testables sans HTTP : on vérifie le type d'exception levée.
