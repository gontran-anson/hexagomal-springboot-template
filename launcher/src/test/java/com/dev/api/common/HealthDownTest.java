package com.dev.api.common;

import com.dev.api.FunctionalTest;
import com.dev.api.common.port.spi.HealthProbePort;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Le chemin 503, de bout en bout : on ajoute au contexte une sonde qui échoue.
 * Montre aussi qu'une sonde n'est qu'un bean {@link HealthProbePort} de plus — aucune autre modification.
 */
class HealthDownTest extends FunctionalTest {

    @TestConfiguration
    static class BrokenDependency {
        @Bean
        HealthProbePort brokenCache() {
            return new HealthProbePort() {
                public String name() { return "cache"; }
                public void check() { throw new IllegalStateException("connection refused"); }
            };
        }
    }

    @Test
    void health_is_503_and_names_the_failing_dependency() throws Exception {
        Reply reply = get("/health");

        assertThat(reply.status()).isEqualTo(503);
        assertThat(reply.body().get("status").asString()).isEqualTo("DOWN");
        assertThat(reply.body().at("/checks/database/status").asString()).isEqualTo("UP");
        assertThat(reply.body().at("/checks/cache/status").asString()).isEqualTo("DOWN");
        assertThat(reply.body().at("/checks/cache/error").asString()).isEqualTo("connection refused");
    }
}
