package com.dev.api.auth.adapter;

import com.dev.api.common.port.spi.HealthProbePort;
import org.springframework.web.client.RestClient;

/** Sonde {@code /health} : le realm Keycloak répond-il ? Sans lui, plus aucune connexion. */
public final class KeycloakHealthProbe implements HealthProbePort {

    private final KeycloakSettings settings;
    private final RestClient http;

    public KeycloakHealthProbe(KeycloakSettings settings, RestClient http) {
        this.settings = settings;
        this.http = http;
    }

    @Override
    public String name() {
        return "keycloak";
    }

    @Override
    public void check() {
        http.get().uri(settings.issuer() + "/.well-known/openid-configuration").retrieve().toBodilessEntity();
    }
}
