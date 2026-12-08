package com.dev.api.common.port.spi;

/**
 * Port SPI (sortant) : « une dépendance externe dont le service a besoin pour fonctionner ».
 *
 * Le domaine ne sait pas ce qu'est une base de données ou un Redis : il sait seulement qu'il existe des
 * choses à sonder. Chaque adaptateur (module {@code infrastructure}) qui l'implémente en {@code @Component}
 * entre automatiquement dans {@code /health}. N'y déclarer que les dépendances <b>obligatoires</b>.
 */
public interface HealthProbePort {

    /** Nom stable affiché dans le rapport (ex. {@code "database"}). */
    String name();

    /** Ne retourne rien si la dépendance répond ; lève une exception sinon. */
    void check() throws Exception;
}
