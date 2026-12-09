package com.dev.api.auth.adapter;

import com.dev.api.auth.model.Credential;
import com.dev.api.common.adapter.persistence.AuditableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "credentials")
class CredentialEntity extends AuditableEntity {

    @Id
    @Column(name = "account_id")
    private UUID id;

    @Column(name = "password_hash")
    private String passwordHash;

    @Column(name = "failed_attempts", nullable = false)
    private int failedAttempts;

    @Column(name = "locked_until")
    private Instant lockedUntil;

    // ponytail: secret TOTP en clair en base, comme chez la plupart des fournisseurs ; le chiffrer (clé hors base) si exigé.
    @Column(name = "totp_secret")
    private String totpSecret;

    @Column(name = "totp_enabled", nullable = false)
    private boolean totpEnabled;

    @Column(name = "totp_last_step", nullable = false)
    private long totpLastStep;

    /** Empreintes SHA-256 des codes de secours, séparées par des virgules. */
    @Column(name = "recovery_codes")
    private String recoveryCodes;

    protected CredentialEntity() {
        // requis par JPA
    }

    static CredentialEntity from(Credential c) {
        CredentialEntity e = new CredentialEntity();
        e.id = c.accountId();
        e.passwordHash = c.passwordHash();
        e.failedAttempts = c.failedAttempts();
        e.lockedUntil = c.lockedUntil();
        e.totpSecret = c.totpSecret();
        e.totpEnabled = c.totpEnabled();
        e.totpLastStep = c.totpLastStep();
        e.recoveryCodes = c.recoveryCodes().isEmpty() ? null : String.join(",", c.recoveryCodes());
        return e;
    }

    Credential toModel() {
        List<String> codes = recoveryCodes == null || recoveryCodes.isEmpty() ? List.of() : Arrays.asList(recoveryCodes.split(","));
        return new Credential(id, passwordHash, failedAttempts, lockedUntil, totpSecret, totpEnabled, totpLastStep, codes);
    }
}
