package com.dev.api.common;

import com.dev.api.common.model.UploadPolicy;
import com.dev.api.common.port.api.FileServicePort;
import com.dev.api.common.port.api.MonitoringServicePort;
import com.dev.api.common.port.spi.HealthProbePort;
import com.dev.api.common.port.spi.ObjectStoragePort;
import com.dev.api.common.service.FileService;
import com.dev.api.common.service.MonitoringService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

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
 */
@Configuration
public class CommonConfiguration {

    /** Toutes les sondes {@link HealthProbePort} du contexte (base, Redis, RabbitMQ, S3… selon les drivers actifs). */
    @Bean
    MonitoringServicePort monitoringService(List<HealthProbePort> probes) {
        Instant jvmStart = Instant.ofEpochMilli(ManagementFactory.getRuntimeMXBean().getStartTime());
        return new MonitoringService(probes, Duration.ofSeconds(3), jvmStart, Clock.systemUTC());
    }

    /** {@code POST /files} : images et PDF, 10 Mo max. Autre besoin → une autre {@link UploadPolicy}. */
    @Bean
    FileServicePort fileService(ObjectStoragePort storage) {
        return new FileService(storage, UploadPolicy.imagesAndPdf());
    }
}
