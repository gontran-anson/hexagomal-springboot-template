package com.dev.api.auth.adapter;

import com.dev.api.auth.model.AuthSession;
import com.dev.api.auth.port.spi.SessionPersistencePort;
import com.dev.api.common.adapter.persistence.JpaCrudAdapter;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
class AuthSessionJpaAdapter extends JpaCrudAdapter<AuthSession, AuthSessionEntity, UUID> implements SessionPersistencePort {

    private final AuthSessionSpringDataRepository sessions;

    AuthSessionJpaAdapter(AuthSessionSpringDataRepository jpa) {
        super(jpa);
        this.sessions = jpa;
    }

    @Override
    protected AuthSessionEntity toEntity(AuthSession model) {
        return AuthSessionEntity.from(model);
    }

    @Override
    protected AuthSession toModel(AuthSessionEntity entity) {
        return entity.toModel();
    }

    @Override
    public Optional<AuthSession> findByRefreshHash(String refreshHash) {
        return sessions.findByRefreshHash(refreshHash).map(AuthSessionEntity::toModel);
    }

    @Override
    public Optional<AuthSession> findByPreviousRefreshHash(String refreshHash) {
        return sessions.findByPreviousRefreshHash(refreshHash).map(AuthSessionEntity::toModel);
    }

    @Override
    public List<AuthSession> findByAccount(UUID accountId) {
        return sessions.findByAccountIdOrderByLastUsedAtDesc(accountId).stream().map(AuthSessionEntity::toModel).toList();
    }
}
