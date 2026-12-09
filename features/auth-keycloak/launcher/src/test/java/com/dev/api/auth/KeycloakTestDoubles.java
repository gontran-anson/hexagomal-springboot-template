package com.dev.api.auth;

import com.dev.api.account.model.Account;
import com.dev.api.account.port.spi.IdentityProviderPort;
import com.dev.api.auth.model.VerifiedToken;
import com.dev.api.auth.port.spi.TokenVerifierPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import java.time.Instant;
import java.util.Optional;

/** Keycloak remplacé pendant les tests fonctionnels : jeton {@code test:<email>}, {@code sub} = {@code test-sub-<email>}. */
@Configuration
class KeycloakTestDoubles {

    @Bean
    @Primary
    TokenVerifierPort fakeKeycloakTokens() {
        return token -> {
            if (!token.startsWith("test:")) return Optional.empty();
            String email = token.substring("test:".length());
            return Optional.of(new VerifiedToken(null, "test-sub-" + email, email, true, "Test", null, Instant.now().plusSeconds(300)));
        };
    }

    @Bean
    @Primary
    IdentityProviderPort fakeKeycloakUsers() {
        return new IdentityProviderPort() {
            @Override
            public String register(Account account) {
                return "test-sub-" + account.email();
            }

            @Override
            public void setEnabled(Account account, boolean enabled) {
            }
        };
    }
}
