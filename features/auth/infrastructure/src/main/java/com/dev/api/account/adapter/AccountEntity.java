package com.dev.api.account.adapter;

import com.dev.api.account.model.Account;
import com.dev.api.account.model.AccountStatus;
import com.dev.api.common.adapter.persistence.AuditableEntity;
import com.dev.api.common.adapter.persistence.Journaled;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapKeyColumn;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Les profils et les rôles ajoutés/retirés d'un compte sont des tables de liaison qui suivent le compte. */
@Entity
@Journaled   // qui a changé quels droits, et quand : le journal le garde (change_log)
@Table(name = "accounts")
class AccountEntity extends AuditableEntity {

    private static final String GRANT = "GRANT";
    private static final String REVOKE = "REVOKE";

    @Id
    private UUID id;

    @Column(name = "email", nullable = false)
    private String email;

    @Column(name = "display_name")
    private String displayName;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private AccountStatus status;

    @Column(name = "external_id")
    private String externalId;

    @Column(name = "email_verified", nullable = false)
    private boolean emailVerified;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "account_profiles", joinColumns = @JoinColumn(name = "account_id"))
    @Column(name = "profile_code")
    private Set<String> profiles = new HashSet<>();

    /** rôle → GRANT | REVOKE */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "account_role_overrides", joinColumns = @JoinColumn(name = "account_id"))
    @MapKeyColumn(name = "role_code")
    @Column(name = "mode")
    private Map<String, String> roleOverrides = new HashMap<>();

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    protected AccountEntity() {
        // requis par JPA
    }

    static AccountEntity from(Account a) {
        AccountEntity e = new AccountEntity();
        e.id = a.id();
        e.email = a.email();
        e.displayName = a.displayName();
        e.status = a.status();
        e.externalId = a.externalId();
        e.emailVerified = a.emailVerified();
        e.profiles = new HashSet<>(a.profiles());
        a.grantedRoles().forEach(r -> e.roleOverrides.put(r, GRANT));
        a.revokedRoles().forEach(r -> e.roleOverrides.put(r, REVOKE));
        e.version = a.version();
        return e.keeping(a.audit());
    }

    Account toModel() {
        return new Account(id, email, displayName, status, externalId, emailVerified, profiles, codes(GRANT), codes(REVOKE), version, audit());
    }

    private Set<String> codes(String mode) {
        return roleOverrides.entrySet().stream().filter(e -> e.getValue().equals(mode)).map(Map.Entry::getKey).collect(Collectors.toSet());
    }
}
