package com.dev.api.common;

import com.dev.api.common.adapter.persistence.ChangeLog;
import jakarta.persistence.EntityManagerFactory;
import org.flywaydb.core.api.Location;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.event.service.spi.EventListenerRegistry;
import org.hibernate.event.spi.EventType;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.flyway.autoconfigure.FlywayConfigurationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.jdbc.support.JdbcUtils;
import org.springframework.jdbc.support.MetaDataAccessException;

import java.sql.DatabaseMetaData;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Une migration s'écrit une fois pour toutes les bases (./hexa db:use change de base à tout moment) : les types qui
 * diffèrent d'une base à l'autre s'y écrivent {@code ${uuid}}, {@code ${instant}}, {@code ${boolean}}, {@code ${double}},
 * {@code ${bigint}}, {@code ${integer}}, {@code ${text}} (texte long : {@code @JdbcTypeCode(SqlTypes.LONG32VARCHAR) @Column(length = Integer.MAX_VALUE) String}) ; ce bean les remplace par le type qu'Hibernate attend sur la base connectée.
 *
 * <pre>
 * CREATE TABLE "users" ("id" ${uuid} PRIMARY KEY, "email" VARCHAR(255) NOT NULL, "created_at" ${instant});
 * </pre>
 * Le reste (VARCHAR(n), NUMERIC(p, s), DATE, identifiants entre guillemets) est déjà commun à toutes les bases.
 *
 * {@code @EnableJpaAuditing} : remplit {@code created_by} / {@code updated_by} (AuditableEntity) avec le bean
 * {@code AuditorAware} de l'outil auth, s'il est installé.
 */
@Configuration
@EnableJpaAuditing
public class DatabaseConfiguration {

    /** Nom renvoyé par le pilote JDBC → types SQL. Ce sont ceux qu'Hibernate valide au démarrage (ddl-auto: validate). */
    static final Map<String, Map<String, String>> SQL_TYPES = Map.of(
            "H2", types("UUID", "TIMESTAMP(6) WITH TIME ZONE", "BOOLEAN", "FLOAT(53)", "BIGINT", "INTEGER", "CLOB", "TIMESTAMP(6)"),
            "PostgreSQL", types("UUID", "TIMESTAMP(6) WITH TIME ZONE", "BOOLEAN", "FLOAT(53)", "BIGINT", "INTEGER", "TEXT", "TIMESTAMP(6)"),
            "MySQL", types("BINARY(16)", "DATETIME(6)", "BIT", "FLOAT(53)", "BIGINT", "INTEGER", "LONGTEXT", "DATETIME(6)"),
            "MariaDB", types("UUID", "DATETIME(6)", "BIT", "FLOAT(53)", "BIGINT", "INTEGER", "LONGTEXT", "DATETIME(6)"),
            "Oracle", types("RAW(16)", "TIMESTAMP(9) WITH TIME ZONE", "BOOLEAN", "BINARY_DOUBLE", "NUMBER(19,0)", "NUMBER(10,0)", "CLOB",
                    "TIMESTAMP(6)"),
            "Microsoft SQL Server", types("UNIQUEIDENTIFIER", "DATETIMEOFFSET(7)", "BIT", "FLOAT(53)", "BIGINT", "INT", "VARCHAR(MAX)",
                    "DATETIME2(6)"),
            "SQLite", types("BLOB", "TIMESTAMP", "BOOLEAN", "FLOAT", "BIGINT", "INTEGER", "CLOB", "TIMESTAMP"));

    private static Map<String, String> types(String uuid, String instant, String bool, String dbl, String bigint, String integer,
                                             String text, String datetime) {
        return Map.of("uuid", uuid, "instant", instant, "boolean", bool, "double", dbl, "bigint", bigint, "integer", integer,
                "text", text, "datetime", datetime);
    }

    /** Journal des modifications ({@code @Journaled}) : branche {@link ChangeLog} sur les événements d'Hibernate. */
    @Bean
    SmartInitializingSingleton changeLogListeners(EntityManagerFactory entityManagers, ChangeLog changeLog) {
        return () -> {
            EventListenerRegistry events = entityManagers.unwrap(SessionFactoryImplementor.class)
                    .getServiceRegistry().requireService(EventListenerRegistry.class);
            events.appendListeners(EventType.POST_INSERT, changeLog);
            events.appendListeners(EventType.POST_UPDATE, changeLog);
            events.appendListeners(EventType.POST_DELETE, changeLog);
            events.appendListeners(EventType.POST_COLLECTION_UPDATE, changeLog);
        };
    }

    @Bean
    FlywayConfigurationCustomizer sqlTypesOfTheConnectedDatabase() {
        return flyway -> {
            String product = productName(flyway.getDataSource());
            Map<String, String> types = SQL_TYPES.get(product);
            if (types == null) {
                throw new IllegalStateException("Base « " + product + " » non prise en charge par les migrations : "
                        + "ajouter ses types dans DatabaseConfiguration.SQL_TYPES.");
            }
            flyway.placeholders(types);
            // Les migrations citent les noms entre guillemets ("order") ; MySQL/MariaDB ne le comprennent qu'avec ANSI_QUOTES.
            if (product.equals("MySQL") || product.equals("MariaDB")) {
                flyway.initSql("SET SESSION sql_mode = CONCAT(@@sql_mode, ',ANSI_QUOTES')");
            }
            // Migrations propres à une base (index plein texte : ./hexa search:index), à côté des migrations communes.
            String vendor = "db/vendor/" + product.toLowerCase(Locale.ROOT);
            if (new ClassPathResource(vendor).exists()) {
                List<Location> locations = new ArrayList<>(List.of(flyway.getLocations()));
                locations.add(new Location("classpath:" + vendor));
                flyway.locations(locations.toArray(Location[]::new));
            }
        };
    }

    private static String productName(javax.sql.DataSource dataSource) {
        try {
            return JdbcUtils.extractDatabaseMetaData(dataSource, DatabaseMetaData::getDatabaseProductName);
        } catch (MetaDataAccessException e) {
            throw new IllegalStateException("Base de données injoignable : " + e.getMessage(), e);
        }
    }
}
