# ADR-0005 — Le schéma est défini par les migrations Flyway, Hibernate ne fait que vérifier

- Statut : accepté
- Date : 2026-12-08

## Contexte

Le projet d'origine utilisait `ddl-auto: update` : Hibernate modifiait le schéma de production au démarrage,
sans revue, sans historique, sans retour arrière, et sans jamais supprimer ni renommer une colonne.

## Décision

- Le schéma est écrit en SQL dans `launcher/src/main/resources/db/migration/V<yyyyMMddHHmmss>__<description>.sql`,
  appliqué par Flyway au démarrage. L'horodatage évite les collisions de numéros entre branches.
- `spring.jpa.hibernate.ddl-auto: validate` : Hibernate vérifie que les entités correspondent aux tables et
  **refuse de démarrer** sinon. Une migration oubliée casse les tests fonctionnels, pas la production.
- Les migrations sont écrites une fois pour toutes les bases : identifiants entre guillemets et en minuscules,
  types variables `${uuid}`, `${instant}`… remplis selon la base ([ADR-0010](0010-outils-optionnels-et-bases-interchangeables.md)).
- Le générateur écrit la migration de chaque module (table, colonnes `created_at`/`updated_at`/`created_by`/`updated_by`/`deleted_at`,
  clés étrangères, index des clés étrangères).
- Une migration appliquée ne se modifie jamais ; on en ajoute une nouvelle.

## Conséquences

- Chaque changement de schéma est relu en PR, versionné, rejouable sur une base vide.
- Les noms de colonnes sont explicites sur les entités (`@Column(name = …)`) : pas de dépendance à la stratégie
  de nommage d'Hibernate.
