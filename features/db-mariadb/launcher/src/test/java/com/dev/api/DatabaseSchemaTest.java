package com.dev.api;

import jakarta.persistence.EntityManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.mariadb.MariaDBContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.sql.DataSource;
import java.sql.Connection;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Les migrations et les entités, vérifiées sur la vraie base (mariadb) : le contexte ne démarre que si Flyway a joué
 * toutes les migrations ET qu'Hibernate a validé chaque entité contre les tables. Les tests fonctionnels, eux,
 * tournent sur H2. Sans Docker, ce test est ignoré. Ajouté et retiré par ./hexa db:use.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
class DatabaseSchemaTest {

    @Container
    @ServiceConnection
    static final MariaDBContainer DB = new MariaDBContainer("mariadb:11.4");

    @Autowired
    DataSource dataSource;

    @Test
    void migrations_and_entities_match_on_the_real_database() throws Exception {
        try (Connection connection = dataSource.getConnection()) {
            assertThat(connection.getMetaData().getDatabaseProductName()).isEqualTo("MariaDB");
        }
    }

    @Autowired
    EntityManager entities;

    @Autowired
    TransactionTemplate transactions;

    @Autowired
    JdbcTemplate jdbc;

    /** Recherche plein texte (./hexa search:index), sur la vraie base : un début de mot est trouvé, pas un milieu. */
    @Test
    void full_text_search_finds_word_starts() {
        jdbc.execute("CREATE FULLTEXT INDEX ft_probe ON change_log (changes)");   // InnoDB : MATCH demande un index
        transactions.executeWithoutResult(status -> entities.createQuery("insert into ChangeLogEntity (id, entity, entityId, action, "
                + "changes, changedAt) values (:id, 'probe', 'x', 'CREATE', 'Un texte sur les montagnes', :at)")
                .setParameter("id", UUID.randomUUID()).setParameter("at", Instant.now()).executeUpdate());

        assertThat(count("+montag*")).isEqualTo(1);
        assertThat(count("+ontagne*")).isZero();
    }

    private long count(String terms) {
        return entities.createQuery("select count(*) from ChangeLogEntity c where search_match_1(c.changes, :terms) = true", Long.class)
                .setParameter("terms", terms).getSingleResult();
    }
}
