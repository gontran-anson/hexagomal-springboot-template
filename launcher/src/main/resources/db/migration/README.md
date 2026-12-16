# Migrations SQL (Flyway)

Le schéma de la base est défini **ici et seulement ici**. Hibernate ne crée rien (`ddl-auto: validate`) :
il vérifie au démarrage que les entités correspondent aux tables.

- Nom : `V<yyyyMMddHHmmss>__<description>.sql` (ex. `V20261208143000__create_users.sql`). L'horodatage évite
  les collisions entre branches. Le générateur de module crée la migration de chaque module.
- **Une migration appliquée ne se modifie jamais** (Flyway refuse de démarrer si son checksum change) :
  on en ajoute une nouvelle (`ALTER TABLE …`).
- **Une migration sert sur toutes les bases** (`./hexa db:use` en change à tout moment) :
  - identifiants entre guillemets et en minuscules : `"users"`, `"created_at"` ;
  - types communs tels quels : `VARCHAR(255)`, `NUMERIC(38, 2)`, `DATE` ;
  - les autres en variables, remplacées par le type de la base connectée (`DatabaseConfiguration`) :

    | Variable | Java | H2 / PostgreSQL | MySQL | Oracle | SQL Server |
    | --- | --- | --- | --- | --- | --- |
    | `${uuid}` | `UUID` | `UUID` | `BINARY(16)` | `RAW(16)` | `UNIQUEIDENTIFIER` |
    | `${instant}` | `Instant` | `TIMESTAMP(6) WITH TIME ZONE` | `DATETIME(6)` | `TIMESTAMP(9) WITH TIME ZONE` | `DATETIMEOFFSET(7)` |
    | `${datetime}` | `LocalDateTime` | `TIMESTAMP(6)` | `DATETIME(6)` | `TIMESTAMP(6)` | `DATETIME2(6)` |
    | `${boolean}` | `Boolean` | `BOOLEAN` | `BIT` | `BOOLEAN` | `BIT` |
    | `${double}` | `Double` | `FLOAT(53)` | `FLOAT(53)` | `BINARY_DOUBLE` | `FLOAT(53)` |
    | `${bigint}` | `Long` | `BIGINT` | `BIGINT` | `NUMBER(19,0)` | `BIGINT` |
    | `${integer}` | `Integer` | `INTEGER` | `INTEGER` | `NUMBER(10,0)` | `INT` |
    | `${text}` | `String` + `@JdbcTypeCode(SqlTypes.LONG32VARCHAR)`, `@Column(length = Integer.MAX_VALUE)` | `CLOB` / `TEXT` | `LONGTEXT` | `CLOB` | `VARCHAR(MAX)` |

    (MariaDB : comme MySQL, sauf `${uuid}` = `UUID`. SQLite : `BLOB`, `TIMESTAMP`, `BOOLEAN`, `FLOAT`, `BIGINT`, `INTEGER`, `CLOB`.)
- Créer une migration : `./hexa migration:create add_phone_to_users`.

Migrations propres à une base : `db/vendor/<base>/` (`postgresql`, `mysql`, `mariadb`…), lues en plus de celles-ci
par la seule base connectée, dans la même suite de versions. `./hexa search:index` y écrit ses index plein texte.
