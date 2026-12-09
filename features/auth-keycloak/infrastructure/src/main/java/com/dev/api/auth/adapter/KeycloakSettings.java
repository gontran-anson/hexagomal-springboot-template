package com.dev.api.auth.adapter;

import java.time.Duration;

/**
 * {@code app.auth.keycloak.*}. {@code clientId}/{@code clientSecret} : client confidentiel de l'API, avec compte de
 * service (rôles {@code realm-management} : {@code manage-users}, {@code view-users}) ; sert à l'introspection et à
 * l'API d'administration. {@code audience} vide : pas de contrôle du {@code aud}.
 */
public record KeycloakSettings(String serverUrl, String realm, String clientId, String clientSecret, String audience,
                               boolean introspect, Duration introspectionCacheTtl) {

    public KeycloakSettings {
        serverUrl = serverUrl.endsWith("/") ? serverUrl.substring(0, serverUrl.length() - 1) : serverUrl;
        if (introspectionCacheTtl == null) introspectionCacheTtl = Duration.ofMinutes(5);
    }

    /** L'émetteur des jetons ({@code iss}) : {@code <server>/realms/<realm>}. */
    public String issuer() {
        return serverUrl + "/realms/" + realm;
    }

    String adminUrl() {
        return serverUrl + "/admin/realms/" + realm;
    }
}
