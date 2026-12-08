package com.dev.api.common.adapter.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.SoftDelete;
import org.hibernate.annotations.SoftDeleteType;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;

/**
 * Base de toute entité JPA : dates de création et de modification, remplies par Hibernate.
 * {@code createdAt} sert aussi d'ordre stable à la pagination ({@link JpaCrudAdapter}).
 *
 * Suppression logique (ADR-0009) : un {@code delete} remplit {@code deleted_at} au lieu d'effacer la ligne, et
 * toute lecture JPA (findById, findAll, existsById, requêtes dérivées, JPQL) ignore les lignes supprimées.
 * La table doit avoir la colonne {@code "deleted_at" TIMESTAMP(6) WITH TIME ZONE} (le générateur l'ajoute).
 * Seules les requêtes SQL natives ({@code nativeQuery = true}) ne filtrent pas : y ajouter {@code deleted_at IS NULL}.
 */
@MappedSuperclass
@SoftDelete(strategy = SoftDeleteType.TIMESTAMP, columnName = "deleted_at")
public abstract class AuditableEntity {

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private Instant updatedAt;

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
