# ADR-0008 — Documentation d'API générée depuis la Javadoc, affichée par Scalar

- Statut : accepté
- Date : 2026-12-08

## Contexte

Une documentation d'API écrite à part (wiki, fichier) se désynchronise du code. Les annotations OpenAPI
(`@Operation`, `@ApiResponse`, `@Schema`) gardent la doc près du code mais doublent la Javadoc, encombrent les
contrôleurs et ajoutent une dépendance Swagger au module `application`. Swagger UI est fonctionnel mais austère.

## Décision

- La spec OpenAPI est générée par springdoc à partir des contrôleurs ; **tous les textes viennent de la Javadoc**
  (lue grâce à `therapi-runtime-javadoc`, capturée à la compilation du module `application`).
- Les réponses d'erreur d'une opération = les exceptions métier **déclarées** dans sa signature (`throws`) ; statut
  lu sur `ApiExceptionHandler`, texte lu sur `@throws` (`OpenApiConfiguration`).
- Aucune annotation OpenAPI dans `application`.
- La page de documentation est **Scalar** (`/docs`, servie par `scalar-webmvc`, sans CDN) ; Swagger UI est retiré.

## Conséquences

- Écrire la Javadoc d'un endpoint = le documenter ; une revue de code relit les deux à la fois.
- `ApiDocumentationTest` casse si la chaîne Javadoc → spec se rompt (ex. processeur d'annotations retiré).
- Les `throws` de contrôleurs déclarent des exceptions non vérifiées : inhabituel en Java, assumé — c'est la
  source des réponses d'erreur documentées.
- Ce que la Javadoc ne sait pas exprimer (exemples de corps, sécurité) passe par `OpenApiConfiguration`, ou en
  dernier recours par une annotation, avec un ADR si cela devient courant.
