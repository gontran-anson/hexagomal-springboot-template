package com.dev.api.account.adapter;

import com.dev.api.account.model.Role;
import com.dev.api.common.adapter.persistence.AuditableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Lecture seule côté API : les rôles viennent des migrations. */
@Entity
@Table(name = "roles")
class RoleEntity extends AuditableEntity {

    @Id
    @Column(name = "code")
    private String id;

    @Column(name = "description")
    private String description;

    protected RoleEntity() {
        // requis par JPA
    }

    static RoleEntity from(Role r) {
        RoleEntity e = new RoleEntity();
        e.id = r.code();
        e.description = r.description();
        return e;
    }

    Role toModel() {
        return new Role(id, description);
    }
}
