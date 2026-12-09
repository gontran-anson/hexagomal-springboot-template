package com.dev.api.account.port.spi;

import com.dev.api.account.model.Account;
import com.dev.api.common.port.spi.CrudPersistencePort;

import java.util.Optional;
import java.util.UUID;

public interface AccountPersistencePort extends CrudPersistencePort<Account, UUID> {

    /** {@code email} déjà normalisé ({@link Account#normalizeEmail}). */
    Optional<Account> findByEmail(String email);

    Optional<Account> findByExternalId(String externalId);

    /** Comptes actifs qui ont ce profil. */
    long countActiveWithProfile(String profile);
}
