package com.dev.api.common.adapter.persistence;

import com.dev.api.common.model.Audit;
import jakarta.persistence.Column;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.MappedSuperclass;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.SoftDelete;
import org.hibernate.annotations.SoftDeleteType;
import org.hibernate.annotations.UpdateTimestamp;
import org.springframework.data.annotation.CreatedBy;
import org.springframework.data.annotation.LastModifiedBy;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.Instant;

/**
 * Base de toute entité JPA : dates de création et de modification, remplies par Hibernate.
 * {@code createdAt} sert aussi d'ordre stable à la pagination ({@link JpaCrudAdapter}).
 *
 * Auteurs ({@code created_by}, {@code updated_by}) : l'identifiant du compte connecté, fourni par le bean
 * {@code AuditorAware} de l'outil auth (Spring Data, {@code @EnableJpaAuditing}). Sans compte (pas d'outil auth,
 * tâche planifiée, message reçu) : {@code null}.
 *
 * Suppression logique (ADR-0009) : un {@code delete} remplit {@code deleted_at} au lieu d'effacer la ligne, et
 * toute lecture JPA (findById, findAll, existsById, requêtes dérivées, JPQL) ignore les lignes supprimées.
 * La table doit avoir la colonne {@code "deleted_at" TIMESTAMP(6) WITH TIME ZONE} (le générateur l'ajoute).
 * Seules les requêtes SQL natives ({@code nativeQuery = true}) ne filtrent pas : y ajouter {@code deleted_at IS NULL}.
 */
@MappedSuperclass
@SoftDelete(strategy = SoftDeleteType.TIMESTAMP, columnName = "deleted_at")
@EntityListeners(AuditingEntityListener.class)
public abstract class AuditableEntity {

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private Instant updatedAt;

    @CreatedBy
    @Column(name = "created_by", updatable = false)
    private String createdBy;

    @LastModifiedBy
    @Column(name = "updated_by")
    private String updatedBy;

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public String getCreatedBy() {
        return createdBy;
    }

    public String getUpdatedBy() {
        return updatedBy;
    }

    /** Dates et auteurs, pour le modèle du domaine. */
    protected Audit audit() {
        return new Audit(createdAt, createdBy, updatedAt, updatedBy);
    }

    /**
     * Reprend les dates et auteurs du modèle ({@code from(model)}) : un enregistrement ne les remet pas à {@code null},
     * et une modification sans changement reste sans effet. Hibernate et Spring Data mettent à jour les valeurs.
     */
    @SuppressWarnings("unchecked")
    protected <E extends AuditableEntity> E keeping(Audit audit) {
        if (audit != null) {
            createdAt = audit.createdAt();
            createdBy = audit.createdBy();
            updatedAt = audit.updatedAt();
            updatedBy = audit.updatedBy();
        }
        return (E) this;
    }
}
