# ADR-0010 — Outils optionnels, ajoutés par commande ; base de données interchangeable

- Statut : accepté
- Date : 2026-12-09

## Contexte

Le template embarquait tous les outils (stockage S3, cache Redis, verrous, RabbitMQ) : leurs dépendances, leur
configuration et leurs tests pesaient sur chaque projet, même ceux qui n'en utilisent aucun. Et la base de données
était figée sur H2/PostgreSQL : passer à MySQL, Oracle… demandait de modifier pom, configuration et migrations à la main.

## Décision

- **Socle minimal** : erreurs, pagination, CRUD, transactions, migrations, doc d'API, santé. Les outils vivent dans
  `features/<outil>/` (fichiers rangés comme dans le projet + manifeste `feature.txt`) et **ne sont pas compilés**
  tant qu'ils ne sont pas ajoutés.
- `./hexa feature:add <outil>` copie les fichiers et insère les blocs du manifeste (dépendances Maven,
  `application.yaml`, `compose.dev.yaml`…) avant les repères `hexa:anchor`, entre `hexa:begin`/`hexa:end <outil>`.
  `feature:remove` fait l'inverse, et refuse si du code hors de l'outil importe encore l'une de ses classes.
  Un outil peut en exiger un autre (`requires: redis`, récursivement) ; l'outil interne part avec le dernier qui
  s'en sert. Deux outils qui s'excluent (`conflicts:`, ex. `auth-local` / `auth-keycloak`) : ajouter l'un remplace
  l'autre, ce qu'ils partagent reste.
- **Migrations d'un outil** : nommées `V{{now}}__x.sql` dans `features/`, horodatées à l'installation (après toutes
  les autres). Au retrait de l'outil, elles **restent** (une migration appliquée ne disparaît pas, ADR-0005) ; si
  l'outil revient, la même est réutilisée.
- **Base de données** : chaque base est un outil `features/db-<base>/` ; `./hexa db:use <base>` retire l'actuelle
  et installe la nouvelle (pilote, module Flyway, URL, service de dev, `DatabaseSchemaTest`). H2 est installée par défaut.
- **Migrations portables** : une migration s'écrit une fois ; les types qui diffèrent sont des variables Flyway
  (`${uuid}`, `${instant}`…) que `DatabaseConfiguration` remplit selon la base connectée, avec exactement les types
  qu'Hibernate valide. Tous les identifiants sont cités (`globally_quoted_identifiers`) pour être identiques partout.
- **Tests** : les tests fonctionnels tournent toujours sur H2 et les outils en mémoire
  (`src/test/resources/config/application.yaml`) ; `DatabaseSchemaTest` valide migrations et entités sur la vraie
  base via Testcontainers (ignoré sans Docker).

## Conséquences

- Un projet n'embarque que ce qu'il utilise ; ajouter ou retirer un outil est une commande, réversible.
- Le code des outils n'est vérifié que lorsqu'ils sont installés : `./hexa features:verify` les installe tous dans
  une copie jetable, joue les tests, change de base, puis les retire (à lancer après toute modification d'un outil).
- Un outil modifié dans un projet (après `feature:add`) n'est plus synchronisé avec `features/` : c'est voulu, le
  code ajouté appartient au projet.
- Changer de base ne migre pas les données ; le SQL natif écrit pour une base peut ne pas passer sur une autre.
- Les migrations écrites avant cette décision (types littéraux `UUID`, `TIMESTAMP … WITH TIME ZONE`) restent
  valables sur H2/PostgreSQL ; `db:use` les signale pour les autres bases.
