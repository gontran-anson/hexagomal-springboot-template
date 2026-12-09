package com.dev.api.auth;

import com.dev.api.FunctionalTest;

/**
 * Jetons des tests fonctionnels, fournisseur Keycloak : pas de Keycloak pendant les tests, {@link KeycloakTestDoubles}
 * accepte {@code test:<email>} comme un jeton Keycloak valide d'adresse vérifiée (le vrai Keycloak : KeycloakTest).
 */
public final class TestAuthentication {

    public static final String ADMIN_EMAIL = "admin@test.local";

    private TestAuthentication() {}

    public static String adminToken(FunctionalTest api) {
        return "test:" + ADMIN_EMAIL;
    }

    /** Un utilisateur Keycloak inconnu de l'API : son compte est créé à sa 1re requête, profil {@code user}. */
    public static String userToken(FunctionalTest api, String email) {
        return "test:" + email;
    }
}
