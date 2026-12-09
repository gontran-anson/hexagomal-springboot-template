package com.dev.api.auth;

import com.dev.api.account.model.Profile;
import com.dev.api.account.port.api.AccountServicePort;
import com.dev.api.auth.adapter.KeycloakHealthProbe;
import com.dev.api.auth.adapter.KeycloakIdentityProvider;
import com.dev.api.auth.adapter.KeycloakSettings;
import com.dev.api.auth.adapter.KeycloakTokenVerifier;
import com.dev.api.common.port.spi.CachePort;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.util.Set;

/**
 * Authentification par Keycloak (outil auth-keycloak) : la connexion (mots de passe, double authentification,
 * SSO, fournisseurs sociaux…) est chez Keycloak ; comptes, profils et rôles restent chez nous, liés par le
 * {@code sub} du jeton.
 */
@Configuration
public class KeycloakAuthConfiguration {

    @Bean
    KeycloakSettings keycloakSettings(Environment environment) {
        return Binder.get(environment).bind("app.auth.keycloak", KeycloakSettings.class)
                .orElseThrow(() -> new IllegalStateException("app.auth.keycloak.* manquant"));
    }

    /** Client HTTP vers Keycloak : délais courts, une requête ne reste pas bloquée sur un Keycloak lent. */
    @Bean
    RestClient keycloakRestClient() {
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build());
        factory.setReadTimeout(Duration.ofSeconds(5));
        return RestClient.builder().requestFactory(factory).build();
    }

    @Bean
    KeycloakTokenVerifier keycloakTokenVerifier(KeycloakSettings settings, RestClient keycloakRestClient, CachePort cache) {
        return new KeycloakTokenVerifier(settings, keycloakRestClient, cache, Clock.systemUTC());
    }

    @Bean
    KeycloakIdentityProvider keycloakIdentityProvider(KeycloakSettings settings, RestClient keycloakRestClient) {
        return new KeycloakIdentityProvider(settings, keycloakRestClient, Clock.systemUTC());
    }

    @Bean
    @ConditionalOnProperty(name = "app.auth.keycloak.health-check", havingValue = "true", matchIfMissing = true)
    KeycloakHealthProbe keycloakHealthProbe(KeycloakSettings settings, RestClient keycloakRestClient) {
        return new KeycloakHealthProbe(settings, keycloakRestClient);
    }

    /**
     * Au démarrage : le compte administrateur ({@code app.auth.admin.email}, profil admin) s'il manque. À sa
     * 1re connexion Keycloak avec cette adresse (vérifiée), il lui est lié.
     */
    @Bean
    ApplicationRunner adminAccount(AccountServicePort accounts, @Value("${app.auth.admin.email:}") String email) {
        return args -> {
            if (!email.isBlank()) accounts.ensureExists(email, "Administrateur", Set.of(Profile.ADMIN));
        };
    }
}
