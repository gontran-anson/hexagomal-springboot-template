package com.dev.api;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import javax.sql.DataSource;
import java.sql.Connection;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Les migrations et les entités, vérifiées sur la vraie base (sqlite) : le contexte ne démarre que si Flyway a joué
 * toutes les migrations ET qu'Hibernate a validé chaque entité contre les tables. Les tests fonctionnels, eux,
 * tournent sur H2. Ajouté et retiré par ./hexa db:use.
 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:sqlite:target/schema-test-${random.uuid}.db?foreign_keys=on")
class DatabaseSchemaTest {

    @Autowired
    DataSource dataSource;

    @Test
    void migrations_and_entities_match_on_the_real_database() throws Exception {
        try (Connection connection = dataSource.getConnection()) {
            assertThat(connection.getMetaData().getDatabaseProductName()).isEqualTo("SQLite");
        }
    }
}
