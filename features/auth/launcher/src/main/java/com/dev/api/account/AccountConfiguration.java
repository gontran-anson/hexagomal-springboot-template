package com.dev.api.account;

import com.dev.api.account.port.api.AccessServicePort;
import com.dev.api.account.port.api.AccountServicePort;
import com.dev.api.account.port.spi.AccountPersistencePort;
import com.dev.api.account.port.spi.IdentityProviderPort;
import com.dev.api.account.port.spi.ProfilePersistencePort;
import com.dev.api.account.port.spi.RolePersistencePort;
import com.dev.api.account.service.AccessService;
import com.dev.api.account.service.AccountService;
import com.dev.api.common.port.spi.CachePort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Comptes, profils, rôles. {@link IdentityProviderPort} vient du fournisseur installé (auth-local ou auth-keycloak). */
@Configuration
public class AccountConfiguration {

    @Bean
    AccountServicePort accountService(AccountPersistencePort accounts, ProfilePersistencePort profiles, RolePersistencePort roles,
                                      IdentityProviderPort identity, CachePort cache) {
        return new AccountService(accounts, profiles, roles, identity, cache);
    }

    @Bean
    AccessServicePort accessService(ProfilePersistencePort profiles, RolePersistencePort roles, CachePort cache) {
        return new AccessService(profiles, roles, cache);
    }
}
