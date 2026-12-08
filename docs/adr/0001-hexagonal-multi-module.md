# ADR-0001 — Hexagonal strict, imposé par des modules Maven

- Statut : accepté
- Date : 2026-12-08

## Contexte

Une architecture hexagonale qui ne repose que sur des conventions de packages se dégrade : un
`import org.springframework…` dans le domaine passe la revue un jour de rush, puis devient la norme.
Le projet d'origine (`payment-ms`) était découpé en modules `domain` / `application` / `infrastructure` /
`launcher`, mais son `domain` dépendait de `spring-boot-starter-web` : la séparation était de façade.

## Décision

- Quatre modules Maven : `domain`, `application` (adaptateurs entrants), `infrastructure` (adaptateurs
  sortants), `launcher` (assemblage).
- **`domain` n'a aucune dépendance de compilation.** Pas même Lombok.
- `application` et `infrastructure` ne dépendent que de `domain` ; seul `launcher` voit tout.
- Les règles intra-module que Maven ne voit pas sont vérifiées par ArchUnit (`ArchitectureTest`).
- À l'intérieur des modules, rangement **par fonctionnalité** (`com.dev.api.<fonctionnalité>.<rôle>`).

## Conséquences

- Une violation de dépendance ne compile pas, ou fait échouer `./mvnw verify`.
- Le domaine se teste sans Spring, en millisecondes.
- Coût : les services du domaine doivent être déclarés en `@Bean` à la main dans `launcher` (une ligne chacun),
  et l'entité JPA est distincte du modèle (une conversion par adaptateur).
