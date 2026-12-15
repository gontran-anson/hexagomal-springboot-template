package com.dev.api.common.adapter.persistence;

import com.dev.api.common.model.Change;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/** Une ligne du journal des modifications (table {@code change_log}) : voir {@link ChangeLog}. */
@Entity
@Table(name = "change_log")
public class ChangeLogEntity {

    @Id
    @Column(name = "id")
    private UUID id;

    @Column(name = "entity", nullable = false)
    private String entity;

    @Column(name = "entity_id", nullable = false)
    private String entityId;

    @Column(name = "action", nullable = false)
    private String action;

    @JdbcTypeCode(SqlTypes.LONG32VARCHAR)
    @Column(name = "changes", length = Integer.MAX_VALUE)
    private String changes;

    @Column(name = "changed_by")
    private String changedBy;

    @Column(name = "changed_at", nullable = false)
    private Instant changedAt;

    protected ChangeLogEntity() {
        // requis par JPA
    }

    ChangeLogEntity(UUID id, String entity, String entityId, String action, String changes, String changedBy, Instant changedAt) {
        this.id = id;
        this.entity = entity;
        this.entityId = entityId;
        this.action = action;
        this.changes = changes;
        this.changedBy = changedBy;
        this.changedAt = changedAt;
    }

    Change toModel() {
        return new Change(id, entity, entityId, action, changes, changedBy, changedAt);
    }
}
