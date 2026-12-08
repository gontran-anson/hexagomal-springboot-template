package com.dev.api.common.adapter.persistence;

import com.dev.api.common.port.spi.HealthProbePort;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;

/**
 * Adaptateur sortant du port {@link HealthProbePort} : la base de données répond-elle ?
 *
 * Il suffit qu'un {@link HealthProbePort} soit un bean Spring pour qu'il entre dans {@code /health} :
 * ajouter une sonde Redis, S3… = ajouter une classe ici, sans toucher au domaine ni au contrôleur.
 */
@Component
public class DatabaseHealthProbe implements HealthProbePort {

    private static final int VALIDATION_TIMEOUT_SECONDS = 2;

    private final DataSource dataSource;

    public DatabaseHealthProbe(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public String name() {
        return "database";
    }

    @Override
    public void check() throws Exception {
        try (Connection connection = dataSource.getConnection()) {
            if (!connection.isValid(VALIDATION_TIMEOUT_SECONDS)) {
                throw new IllegalStateException("connection is not valid");
            }
        }
    }
}
