package com.dev.api.common;

import com.dev.api.FunctionalTest;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class CommonEndpointsTest extends FunctionalTest {

    @Test
    void ping_answers_pong() throws Exception {
        Reply reply = get("/ping");

        assertThat(reply.status()).isEqualTo(200);
        assertThat(reply.body().get("message").asString()).isEqualTo("pong");
    }

    @Test
    void health_is_up_and_never_cached_when_the_database_answers() throws Exception {
        Reply reply = get("/health");

        assertThat(reply.status()).isEqualTo(200);
        assertThat(reply.body().get("status").asString()).isEqualTo("UP");
        assertThat(reply.body().at("/checks/database/status").asString()).isEqualTo("UP");
        assertThat(reply.raw().headers().firstValue("Cache-Control")).hasValue("no-store");
    }

    @Test
    void uptime_reports_a_start_in_the_past() throws Exception {
        Reply reply = get("/uptime");

        assertThat(reply.status()).isEqualTo(200);
        assertThat(Instant.parse(reply.body().get("startedAt").asString())).isBefore(Instant.now());
        assertThat(Duration.parse(reply.body().get("uptime").asString())).isPositive();
        assertThat(reply.body().get("uptimeSeconds").asLong()).isNotNegative();
    }

    @Test
    void openapi_operation_ids_and_schemas_are_unique() throws Exception {
        Reply reply = get("/v3/api-docs");

        assertThat(reply.body().at("/paths/~1health/get/operationId").asString()).isEqualTo("health");
        assertThat(reply.body().at("/paths/~1ping/get/operationId").asString()).isEqualTo("ping");
        assertThat(reply.body().at("/paths/~1uptime/get/operationId").asString()).isEqualTo("uptime");
        // Deux DTO de même nom simple s'écraseraient dans la spec : chaque schéma doit être présent.
        assertThat(reply.body().at("/components/schemas").propertyNames())
                .contains("HealthResponse", "PingResponse", "UptimeResponse", "StoredFileResponse");
    }
}
