package com.dev.api.account.adapter;

import com.dev.api.account.model.Profile;
import com.dev.api.common.adapter.persistence.AuditableEntity;
import com.dev.api.common.adapter.persistence.Journaled;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.util.HashSet;
import java.util.Set;

@Entity
@Journaled   // qui a changé quels droits, et quand : le journal le garde (change_log)
@Table(name = "profiles")
class ProfileEntity extends AuditableEntity {

    @Id
    @Column(name = "code")
    private String id;

    @Column(name = "name", nullable = false)
    private String name;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "profile_roles", joinColumns = @JoinColumn(name = "profile_code"))
    @Column(name = "role_code")
    private Set<String> roles = new HashSet<>();

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    protected ProfileEntity() {
        // requis par JPA
    }

    static ProfileEntity from(Profile p) {
        ProfileEntity e = new ProfileEntity();
        e.id = p.code();
        e.name = p.name();
        e.roles = new HashSet<>(p.roles());
        e.version = p.version();
        return e.keeping(p.audit());
    }

    Profile toModel() {
        return new Profile(id, name, roles, version, audit());
    }
}
