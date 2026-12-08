package com.dev.api.common.service;

import com.dev.api.common.model.HealthReport;
import com.dev.api.common.model.HealthReport.Status;
import com.dev.api.common.port.spi.HealthProbePort;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Test unitaire de domaine : pas de Spring, pas de mock — les ports SPI sont remplacés par des implémentations
 * écrites à la main. C'est le bénéfice direct de l'hexagonal : le cœur se teste en millisecondes.
 */
class MonitoringServiceTest {

    private static final Duration TIMEOUT = Duration.ofMillis(200);
    private static final Instant START = Instant.parse("2026-01-01T10:00:00Z");
    private static final Clock NOW = Clock.fixed(Instant.parse("2026-01-01T11:30:15Z"), ZoneOffset.UTC);

    private static MonitoringService service(HealthProbePort... probes) {
        return new MonitoringService(List.of(probes), TIMEOUT, START, NOW);
    }

    @Test
    void up_when_every_probe_answers() {
        HealthReport report = service(probe("database", () -> {}), probe("cache", () -> {})).checkHealth();

        assertThat(report.status()).isEqualTo(Status.UP);
        assertThat(report.checks()).containsOnlyKeys("database", "cache");
        assertThat(report.checks().get("database").error()).isNull();
    }

    @Test
    void down_with_the_error_when_one_probe_fails() {
        HealthReport report = service(
                probe("database", () -> {}),
                probe("cache", () -> { throw new IllegalStateException("connection refused"); })
        ).checkHealth();

        assertThat(report.status()).isEqualTo(Status.DOWN);
        assertThat(report.checks().get("database").status()).isEqualTo(Status.UP);
        assertThat(report.checks().get("cache").error()).isEqualTo("connection refused");
    }

    @Test
    void down_when_a_probe_hangs_past_the_timeout() {
        long start = System.nanoTime();
        HealthReport report = service(probe("slow", () -> Thread.sleep(5_000))).checkHealth();

        assertThat(report.status()).isEqualTo(Status.DOWN);
        assertThat(report.checks().get("slow").error()).startsWith("timeout");
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(2));
    }

    @Test
    void up_when_there_is_nothing_to_probe() {
        assertThat(service().checkHealth().status()).isEqualTo(Status.UP);
    }

    @Test
    void uptime_is_the_time_elapsed_since_start() {
        assertThat(service().uptime().startedAt()).isEqualTo(START);
        assertThat(service().uptime().duration()).isEqualTo(Duration.ofHours(1).plusMinutes(30).plusSeconds(15));
    }

    private interface Check {
        void run() throws Exception;
    }

    private static HealthProbePort probe(String name, Check check) {
        return new HealthProbePort() {
            public String name() { return name; }
            public void check() throws Exception { check.run(); }
        };
    }
}
