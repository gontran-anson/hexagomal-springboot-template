package com.dev.api.common.port.api;

import com.dev.api.common.model.HealthReport;
import com.dev.api.common.model.Uptime;

/**
 * Port API (entrant) : ce que les adaptateurs entrants (contrôleurs…) peuvent demander au domaine sur l'état du service.
 * Implémenté par {@code MonitoringService}.
 */
public interface MonitoringServicePort {

    /** Interroge toutes les sondes (en parallèle, bornées dans le temps). Ne lève jamais. */
    HealthReport checkHealth();

    Uptime uptime();
}
