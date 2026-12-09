package com.dev.api.auth.adapter;

import com.dev.api.auth.model.AuthSession;
import com.dev.api.common.adapter.persistence.AuditableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "auth_sessions")
class AuthSessionEntity extends AuditableEntity {

    @Id
    private UUID id;

    @Column(name = "account_id", nullable = false)
    private UUID accountId;

    @Column(name = "refresh_hash", nullable = false)
    private String refreshHash;

    @Column(name = "previous_refresh_hash")
    private String previousRefreshHash;

    @Column(name = "started_at", nullable = false)
    private Instant startedAt;

    @Column(name = "last_used_at", nullable = false)
    private Instant lastUsedAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "ip")
    private String ip;

    @Column(name = "user_agent")
    private String userAgent;

    protected AuthSessionEntity() {
        // requis par JPA
    }

    static AuthSessionEntity from(AuthSession s) {
        AuthSessionEntity e = new AuthSessionEntity();
        e.id = s.id();
        e.accountId = s.accountId();
        e.refreshHash = s.refreshHash();
        e.previousRefreshHash = s.previousRefreshHash();
        e.startedAt = s.startedAt();
        e.lastUsedAt = s.lastUsedAt();
        e.expiresAt = s.expiresAt();
        e.ip = s.ip();
        e.userAgent = s.userAgent();
        return e;
    }

    AuthSession toModel() {
        return new AuthSession(id, accountId, refreshHash, previousRefreshHash, startedAt, lastUsedAt, expiresAt, ip, userAgent);
    }
}
