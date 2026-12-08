package com.dev.api.common.service;

import com.dev.api.common.model.HealthReport;
import com.dev.api.common.model.HealthReport.Check;
import com.dev.api.common.model.Uptime;
import com.dev.api.common.port.api.MonitoringServicePort;
import com.dev.api.common.port.spi.HealthProbePort;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Implémente {@link MonitoringServicePort}.
 *
 * Santé : sondes interrogées <b>en parallèle</b> (une requête suffit à voir tout ce qui est cassé), <b>bornées
 * dans le temps</b> (une dépendance qui ne répond jamais ne fait pas pendre la sonde), et l'échec d'une sonde
 * est une donnée du rapport, jamais une exception.
 *
 * Uptime : heure de démarrage et horloge <b>injectées</b> — testable avec {@code Clock.fixed}.
 */
public final class MonitoringService implements MonitoringServicePort {

    private final List<HealthProbePort> probes;
    private final Duration probeTimeout;
    private final Instant startedAt;
    private final Clock clock;

    public MonitoringService(List<HealthProbePort> probes, Duration probeTimeout, Instant startedAt, Clock clock) {
        this.probes = List.copyOf(probes);
        this.probeTimeout = probeTimeout;
        this.startedAt = startedAt;
        this.clock = clock;
    }

    @Override
    public HealthReport checkHealth() {
        // ponytail: pool commun du JDK — une sonde qui pend occupe un thread jusqu'à son propre timeout.
        // Passer à un executor dédié (ou virtual threads en Java 21) si le nombre de sondes grandit.
        Map<String, CompletableFuture<Check>> running = new LinkedHashMap<>();
        for (HealthProbePort probe : probes) {
            running.put(probe.name(), CompletableFuture
                    .supplyAsync(() -> run(probe))
                    .completeOnTimeout(Check.down("timeout after " + probeTimeout.toMillis() + " ms"),
                            probeTimeout.toMillis(), TimeUnit.MILLISECONDS));
        }

        Map<String, Check> checks = new LinkedHashMap<>();
        running.forEach((name, future) -> checks.put(name, future.join()));
        return HealthReport.of(checks);
    }

    @Override
    public Uptime uptime() {
        return new Uptime(startedAt, Duration.between(startedAt, clock.instant()));
    }

    private static Check run(HealthProbePort probe) {
        try {
            probe.check();
            return Check.up();
        } catch (Exception e) {
            return Check.down(e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
        }
    }
}
