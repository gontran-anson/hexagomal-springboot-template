# Migrations SQL (Flyway)

Le schéma de la base est défini **ici et seulement ici**. Hibernate ne crée rien (`ddl-auto: validate`) :
il vérifie au démarrage que les entités correspondent aux tables.

- Nom : `V<yyyyMMddHHmmss>__<description>.sql` (ex. `V20261208143000__create_users.sql`). L'horodatage évite
  les collisions entre branches. Le générateur de module crée la migration de chaque module.
- **Une migration appliquée ne se modifie jamais** (Flyway refuse de démarrer si son checksum change) :
  on en ajoute une nouvelle (`ALTER TABLE …`).
- SQL portable H2 ⇄ PostgreSQL (H2 tourne en mode PostgreSQL). Identifiants entre guillemets et en minuscules.
