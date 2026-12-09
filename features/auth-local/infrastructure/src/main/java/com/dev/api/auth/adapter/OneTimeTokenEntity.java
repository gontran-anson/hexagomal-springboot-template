package com.dev.api.auth.adapter;

import com.dev.api.auth.model.OneTimeToken;
import com.dev.api.auth.model.TokenPurpose;
import com.dev.api.common.adapter.persistence.AuditableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "one_time_tokens")
class OneTimeTokenEntity extends AuditableEntity {

    @Id
    private UUID id;

    @Column(name = "account_id", nullable = false)
    private UUID accountId;

    @Enumerated(EnumType.STRING)
    @Column(name = "purpose", nullable = false)
    private TokenPurpose purpose;

    @Column(name = "token_hash", nullable = false)
    private String tokenHash;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    protected OneTimeTokenEntity() {
        // requis par JPA
    }

    static OneTimeTokenEntity from(OneTimeToken t) {
        OneTimeTokenEntity e = new OneTimeTokenEntity();
        e.id = t.id();
        e.accountId = t.accountId();
        e.purpose = t.purpose();
        e.tokenHash = t.tokenHash();
        e.expiresAt = t.expiresAt();
        return e;
    }

    OneTimeToken toModel() {
        return new OneTimeToken(id, accountId, purpose, tokenHash, expiresAt);
    }
}
