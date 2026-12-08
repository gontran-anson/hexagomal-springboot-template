package com.dev.api.common.adapter.persistence;

import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Test d'adaptateur : contre une vraie base (H2 en mémoire), sans contexte Spring.
 * On teste ce que l'adaptateur fait réellement avec la technologie, pas un mock de celle-ci.
 */
class DatabaseHealthProbeTest {

    @Test
    void passes_when_the_database_answers() {
        assertThatCode(() -> new DatabaseHealthProbe(h2("jdbc:h2:mem:probe")).check()).doesNotThrowAnyException();
    }

    @Test
    void fails_when_the_database_is_unreachable() {
        // Port 1 : rien n'y écoute, la connexion est refusée immédiatement.
        assertThatThrownBy(() -> new DatabaseHealthProbe(h2("jdbc:h2:tcp://localhost:1/nope")).check())
                .isInstanceOf(Exception.class);
    }

    private static JdbcDataSource h2(String url) {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL(url);
        return dataSource;
    }
}
