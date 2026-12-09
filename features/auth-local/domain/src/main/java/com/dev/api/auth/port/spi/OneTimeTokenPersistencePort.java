package com.dev.api.auth.port.spi;

import com.dev.api.auth.model.OneTimeToken;
import com.dev.api.auth.model.TokenPurpose;
import com.dev.api.common.port.spi.CrudPersistencePort;

import java.util.Optional;
import java.util.UUID;

public interface OneTimeTokenPersistencePort extends CrudPersistencePort<OneTimeToken, UUID> {

    Optional<OneTimeToken> findByTokenHash(String tokenHash);

    /** Un nouveau lien annule les précédents de même usage. */
    void deleteAllOf(UUID accountId, TokenPurpose purpose);
}
