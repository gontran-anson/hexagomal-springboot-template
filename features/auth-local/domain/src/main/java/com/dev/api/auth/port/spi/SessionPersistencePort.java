package com.dev.api.auth.port.spi;

import com.dev.api.auth.model.AuthSession;
import com.dev.api.common.port.spi.CrudPersistencePort;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Révoquer une session = la supprimer ({@code deleteById}). */
public interface SessionPersistencePort extends CrudPersistencePort<AuthSession, UUID> {

    Optional<AuthSession> findByRefreshHash(String refreshHash);

    Optional<AuthSession> findByPreviousRefreshHash(String refreshHash);

    List<AuthSession> findByAccount(UUID accountId);
}
