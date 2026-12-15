package com.dev.api.common;

import com.dev.api.common.port.api.ChangeLogServicePort;
import com.dev.api.common.port.api.MonitoringServicePort;
import com.dev.api.common.port.spi.ChangeLogPersistencePort;
import com.dev.api.common.port.spi.HealthProbePort;
import com.dev.api.common.service.ChangeLogService;
import com.dev.api.common.service.MonitoringService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.lang.management.ManagementFactory;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Câblage du module {@code common} : c'est ici, et seulement ici, que les services du domaine (Java pur)
 * deviennent des beans Spring et reçoivent leurs ports SPI (implémentés par les adaptateurs d'infrastructure).
 *
 * Une {@code *Configuration} par fonctionnalité : {@code UserConfiguration}, {@code OrderConfiguration}…
 *
 * {@code @EnableScheduling} : les méthodes {@code @Scheduled} des beans tournent (tâches planifiées, outbox des messages).
 */
@Configuration
@EnableScheduling
public class CommonConfiguration {

    /** Toutes les sondes {@link HealthProbePort} du contexte (base, Redis, RabbitMQ, S3… selon les drivers actifs). */
    @Bean
    MonitoringServicePort monitoringService(List<HealthProbePort> probes) {
        Instant jvmStart = Instant.ofEpochMilli(ManagementFactory.getRuntimeMXBean().getStartTime());
        return new MonitoringService(probes, Duration.ofSeconds(3), jvmStart, Clock.systemUTC());
    }

    /** Journal des modifications ({@code @Journaled}) : lu par l'API seulement avec l'outil auth ({@code GET /changes}). */
    @Bean
    ChangeLogServicePort changeLogService(ChangeLogPersistencePort changes) {
        return new ChangeLogService(changes);
    }
}
