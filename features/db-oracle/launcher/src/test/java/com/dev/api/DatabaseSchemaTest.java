package com.dev.api;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.oracle.OracleContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.sql.DataSource;
import java.sql.Connection;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Les migrations et les entités, vérifiées sur la vraie base (oracle) : le contexte ne démarre que si Flyway a joué
 * toutes les migrations ET qu'Hibernate a validé chaque entité contre les tables. Les tests fonctionnels, eux,
 * tournent sur H2. Sans Docker, ce test est ignoré. Ajouté et retiré par ./hexa db:use.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
class DatabaseSchemaTest {

    @Container
    @ServiceConnection
    static final OracleContainer DB = new OracleContainer("gvenzl/oracle-free:23-slim-faststart")
            .withStartupTimeout(Duration.ofMinutes(10));   // Oracle démarre lentement (premier lancement : plusieurs minutes)

    @Autowired
    DataSource dataSource;

    @Test
    void migrations_and_entities_match_on_the_real_database() throws Exception {
        try (Connection connection = dataSource.getConnection()) {
            assertThat(connection.getMetaData().getDatabaseProductName()).isEqualTo("Oracle");
        }
    }
}
