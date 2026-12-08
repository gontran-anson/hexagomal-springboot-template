package com.dev.api.common.controller;

import com.dev.api.common.model.HealthReport;
import com.dev.api.common.model.Uptime;
import com.dev.api.common.port.api.MonitoringServicePort;
import com.fasterxml.jackson.annotation.JsonInclude;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * État du service, pour les sondes de l'orchestrateur (Kubernetes…) et le monitoring.
 *
 * {@code /ping} : le processus répond (liveness). {@code /health} : ses dépendances aussi (readiness).
 * {@code /uptime} : depuis quand il tourne.
 */
@RestController
public class MonitoringController {

    /**
     * Réponse de {@code /ping}.
     *
     * @param message toujours {@code pong}. Ex. {@code pong}
     */
    public record PingResponse(String message) {}

    /**
     * État du service et de chacune de ses dépendances obligatoires.
     *
     * @param status {@code UP} si toutes les dépendances répondent, sinon {@code DOWN}. Ex. {@code UP}
     * @param checks une entrée par dépendance ({@code database}, {@code redis}, {@code rabbitmq}, {@code storage}…).
     *               Ex. <code>{"database": {"status": "UP"}, "redis": {"status": "DOWN", "error": "connection refused"}}</code>
     */
    public record HealthResponse(String status, Map<String, Check> checks) {

        /**
         * État d'une dépendance.
         *
         * @param status {@code UP} ou {@code DOWN}. Ex. {@code DOWN}
         * @param error  la cause, seulement si {@code DOWN}. Ex. {@code connection refused}
         */
        @JsonInclude(JsonInclude.Include.NON_NULL)
        public record Check(String status, String error) {}

        static HealthResponse from(HealthReport report) {
            Map<String, Check> checks = new LinkedHashMap<>();
            report.checks().forEach((name, c) -> checks.put(name, new Check(c.status().name(), c.error())));
            return new HealthResponse(report.status().name(), checks);
        }
    }

    /**
     * Depuis quand le service tourne.
     *
     * @param startedAt     démarrage de la JVM, en UTC. Ex. {@code 2026-01-31T08:00:00Z}
     * @param uptime        durée écoulée, en ISO-8601. Ex. {@code PT1H30M15S}
     * @param uptimeSeconds la même durée, en secondes (pratique pour le monitoring). Ex. {@code 5415}
     */
    public record UptimeResponse(Instant startedAt, String uptime, long uptimeSeconds) {}

    private final MonitoringServicePort monitoring;

    public MonitoringController(MonitoringServicePort monitoring) {
        this.monitoring = monitoring;
    }

    /**
     * Vérifier que le service répond.
     *
     * Ne touche à aucune dépendance : répond tant que le processus est vivant (sonde de liveness).
     *
     * @return toujours {@code pong}
     */
    @GetMapping("/ping")
    public PingResponse ping() {
        return new PingResponse("pong");
    }

    /**
     * Vérifier que le service peut servir.
     *
     * Interroge en parallèle chaque dépendance obligatoire (base de données, et selon la configuration Redis,
     * RabbitMQ, stockage S3), 3 s maximum chacune. Rend <b>200</b> si toutes répondent, <b>503</b> sinon
     * (sonde de readiness). Jamais mis en cache.
     *
     * ⚠️ Le corps nomme les dépendances et leurs erreurs : ne pas l'exposer tel quel sur Internet.
     *
     * @return toutes les dépendances répondent
     * @response 503 au moins une dépendance ne répond pas ({@code status: DOWN}) ; le corps dit laquelle et pourquoi
     * @header Cache-Control {@code no-store} : un état de santé ne se met jamais en cache
     */
    @GetMapping("/health")
    public ResponseEntity<HealthResponse> health() {
        HealthReport report = monitoring.checkHealth();
        return ResponseEntity
                .status(report.isUp() ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE)
                .cacheControl(CacheControl.noStore())
                .body(HealthResponse.from(report));
    }

    /**
     * Savoir depuis quand le service tourne.
     *
     * @return l'heure de démarrage et la durée écoulée
     */
    @GetMapping("/uptime")
    public UptimeResponse uptime() {
        Uptime uptime = monitoring.uptime();
        return new UptimeResponse(uptime.startedAt(), uptime.duration().toString(), uptime.duration().toSeconds());
    }
}
