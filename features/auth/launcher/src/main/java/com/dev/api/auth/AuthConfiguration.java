package com.dev.api.auth;

import com.dev.api.account.port.api.AccountServicePort;
import com.dev.api.account.port.spi.AccountPersistencePort;
import com.dev.api.auth.controller.AuthCookies;
import com.dev.api.auth.port.api.AuthenticationServicePort;
import com.dev.api.auth.port.spi.TokenVerifierPort;
import com.dev.api.auth.service.AuthenticationService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Set;

/** Authentification des requêtes. {@link TokenVerifierPort} vient du fournisseur installé (auth-local ou auth-keycloak). */
@Configuration
public class AuthConfiguration {

    @Bean
    AuthenticationServicePort authenticationService(TokenVerifierPort tokens, AccountPersistencePort accounts,
                                                    AccountServicePort accountService,
                                                    @Value("${app.auth.default-profiles:user}") Set<String> defaultProfiles) {
        return new AuthenticationService(tokens, accounts, accountService, defaultProfiles);
    }

    @Bean
    AuthCookies authCookies(@Value("${app.auth.cookie.enabled:false}") boolean enabled,
                            @Value("${app.auth.cookie.access-name:access_token}") String accessName,
                            @Value("${app.auth.cookie.refresh-name:refresh_token}") String refreshName,
                            @Value("${app.auth.cookie.secure:true}") boolean secure,
                            @Value("${app.auth.cookie.same-site:Strict}") String sameSite) {
        return new AuthCookies(enabled, accessName, refreshName, secure, sameSite);
    }
}
