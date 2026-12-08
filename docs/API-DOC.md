# Documentation de l'API (OpenAPI + Scalar, nourrie par la Javadoc)

| URL | Quoi |
| --- | --- |
| [`/docs`](http://localhost:8080/docs) | La documentation interactive ([Scalar](https://scalar.com)) : lire, essayer les requêtes, copier des exemples (curl, JS, Java…) |
| [`/v3/api-docs`](http://localhost:8080/v3/api-docs) | La spec OpenAPI brute (JSON) : générer un client, importer dans Postman / Bruno… |

**On n'écrit pas la doc d'API à part : on écrit la Javadoc des contrôleurs et des DTO.** À la compilation,
`therapi-runtime-javadoc` l'enregistre dans le jar (`application/pom.xml`) ; au démarrage, springdoc la lit pour
construire la spec, et Scalar l'affiche. Aucune annotation `@Operation` / `@Schema` : la Javadoc suffit, et sert
aussi à qui lit le code. → [ADR-0008](adr/0008-doc-api-par-la-javadoc.md)

## Ce que devient chaque ligne

```java
/**
 * Les commandes des clients.                              ← description du groupe « Order » dans /docs
 */
@RestController
@RequestMapping("/orders")
public class OrderController {

    /**
     * Annuler une commande.                               ← 1re phrase : titre de l'opération (summary)
     *
     * Une commande expédiée ne peut plus être annulée.    ← tout le texte : description (Markdown / HTML)
     *
     * @param id identifiant de la commande                ← description du paramètre
     * @return la commande annulée                         ← description de la réponse de succès
     * @throws NotFoundException aucune commande avec cet identifiant   ← réponse 404, avec ce texte
     * @throws BusinessRuleException commande déjà expédiée             ← réponse 422, avec ce texte
     */
    @PostMapping("/{id}/cancel")
    public OrderResponse cancelOrder(@PathVariable UUID id) throws NotFoundException, BusinessRuleException { … }
}

/**
 * Une commande.                                           ← description du schéma
 *
 * @param id     identifiant, attribué par le serveur      ← description de chaque champ
 * @param amount montant TTC, en euros
 */
public record OrderResponse(UUID id, BigDecimal amount) {}
```

| Source | Dans la spec / dans `/docs` |
| --- | --- |
| Nom de la méthode | `operationId` (unique dans l'API : ADR-0003) |
| Javadoc de la classe du contrôleur | Description du groupe ; nom du groupe = nom de la classe sans `Controller` |
| 1re phrase de la méthode | Titre de l'opération |
| Texte de la méthode | Description de l'opération |
| `@param` de la méthode | Description du paramètre (chemin, requête) |
| `@return` | Description de la réponse de succès |
| `Ex. {@code …}` dans un `@param` | Exemple du champ ou du paramètre |
| `@response 503 …`, `@header Nom …` | Réponse ou en-tête supplémentaire |
| `throws X` dans la signature **+** `@throws X texte` | Une réponse d'erreur : statut lu sur `ApiExceptionHandler`, texte de la Javadoc, corps `ProblemDetail` |
| `@Valid` sur un paramètre | Réponse `400` (détail par champ) |
| `@ResponseStatus(HttpStatus.CREATED)` | Code de succès `201` au lieu de `200` |
| Javadoc d'un record + ses `@param` | Description du schéma et de chacun de ses champs |
| Contraintes `@NotBlank`, `@Size`… | Champ obligatoire, longueurs… (déduit par springdoc) |

## Aller plus loin : exemples, réponses et en-têtes

```java
/**
 * Vérifier que le service peut servir.
 *
 * Rend **200** si toutes les dépendances répondent, **503** sinon.
 *
 * @return toutes les dépendances répondent
 * @response 503 au moins une dépendance ne répond pas          ← réponse de plus, même corps que le succès
 * @header Cache-Control {@code no-store} : jamais mis en cache  ← en-tête des réponses de succès
 */

/**
 * @param uptimeSeconds durée en secondes. Ex. {@code 5415}       ← exemple typé (nombre) affiché par Scalar
 * @param checks        une entrée par dépendance.
 *                      Ex. <code>{"database": {"status": "UP"}}</code>   ← exemple JSON : <code>, pas {@code}
 */
```

| Convention | Effet |
| --- | --- |
| `Ex. {@code valeur}` (ou `Exemple : {@code …}`) dans un `@param` | Exemple du champ / paramètre, typé selon le schéma (nombre, booléen, objet JSON…). Retiré du texte, Scalar l'affiche à part et l'utilise dans les exemples de requête et de réponse. |
| `Ex. <code>{…}</code>` | Pour un exemple qui contient des accolades (objet JSON) : `{@code}` s'arrêterait à la première `}`. |
| `@response <code> <texte>` | Réponse supplémentaire (ex. `503`), avec le même corps que la réponse de succès |
| `@header <Nom> <texte>` | En-tête documenté sur les réponses de succès |

Ajouté automatiquement, sans rien écrire :

- un exemple de corps d'erreur (`ProblemDetail`) pour chaque réponse d'erreur, avec le texte du `@throws` ; pour
  un `400`, un `errors` construit avec les vrais champs obligatoires du corps ;
- `413` sur les envois de fichiers, `500` sur toutes les opérations ;
- l'en-tête `Location` sur un `201` ; un corps binaire (`application/octet-stream`) pour un `Resource` ;
- le classement : groupes **Métier** puis **Socle technique** (package `common`) dans la barre latérale,
  collection avant élément (`/users` puis `/users/{id}`), réponses par code.

Le générateur écrit ces exemples pour chaque CRUD, avec des valeurs plausibles devinées d'après le nom du champ
(`email` → `alice.martin@example.com`, `title` → `Premier article`…) : les remplacer par de vraies valeurs métier.

## L'introduction

Le texte d'accueil de `/docs` (démarrage rapide, conventions, pagination, erreurs, surveillance, sécurité) est
un fichier Markdown : [`launcher/src/main/resources/openapi/introduction.md`](../launcher/src/main/resources/openapi/introduction.md).
Ses titres `##` deviennent des entrées de la barre latérale. Le compléter avec ce qui vaut pour toute l'API
(authentification, limites de débit, versions…).

## Les règles

- **Chaque méthode de contrôleur a sa Javadoc** : une 1re phrase courte à l'infinitif (« Créer un utilisateur. »),
  puis ce qu'un client doit savoir (règles, cas particuliers). Pas de détail d'implémentation : c'est public.
- **Chaque erreur métier possible est déclarée** dans la signature **et** documentée par `@throws`. Les exceptions
  métier sont non vérifiées : `throws` ne change rien au code, il sert à la doc. Sans `throws`, pas de réponse
  d'erreur dans la spec (le `@throws` seul est ignoré).
- **Chaque champ de DTO a son `@param`** quand son nom ne suffit pas (unité, format, valeurs possibles).
- Écrire `{@code x}`, `<b>…</b>` ou du Markdown ; **pas de `{@link …}`** dans les contrôleurs et DTO : il s'afficherait tel quel.
- **La Javadoc d'un contrôleur ou d'un DTO est publique** : les notes pour les développeurs vont dans des
  commentaires `//`, pas dans la Javadoc.
- Erreurs communes à toutes les opérations (`413`, `500`) et format des erreurs : décrits une fois dans
  l'en-tête de l'API (`OpenApiConfiguration`).
- Le [générateur](GENERATEUR.md) écrit cette Javadoc pour les CRUD : la compléter quand on ajoute des règles.

`ApiDocumentationTest` vérifie que la chaîne Javadoc → spec fonctionne (titre, paramètres, réponses, champs).

## Configuration

Dans `application.yaml` :

```yaml
springdoc:
  packages-to-scan: com.dev.api          # nos contrôleurs seulement
  override-with-generic-response: false  # erreurs par opération (pas toutes partout)
scalar:
  enabled: true
  path: /docs
  url: /v3/api-docs
  show-developer-tools: never   # pas de barre « Deploy API / Generate SDK » de scalar.com
  agent: { disabled: true }     # pas d'assistant IA
  telemetry: false              # aucun envoi vers scalar.com
```

La page et son script sont servis par l'application (aucun CDN). Seules les polices par défaut sont chargées
depuis scalar.com : `scalar.with-default-fonts: false` pour un fonctionnement 100 % hors ligne.

Titre : `app.api-doc.title` ; version : celle du `pom.xml` ; tout le reste de l'enrichissement :
`launcher/…/common/OpenApiEnricher.java` (documenté en tête de classe).
Thème, mise en page, clients mis en avant : propriétés `scalar.*` (`theme`, `layout`, `hidden-clients`…), voir
[la doc de Scalar](https://scalar.com).

**En production** : la spec décrit toute l'API. Si elle ne doit pas être publique, désactiver la page et la spec
(`scalar.enabled: false`, `springdoc.api-docs.enabled: false`) ou les protéger avec l'authentification.
