package com.dev.api.common.adapter.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.domain.Persistable;

import java.time.Instant;

/**
 * Une requête reçue avec {@code Idempotency-Key} (table {@code idempotency_keys}) et, une fois traitée, sa réponse,
 * rejouée telle quelle si la même requête revient. {@code status} {@code null} = en cours de traitement.
 */
@Entity
@Table(name = "idempotency_keys")
public class IdempotencyKeyEntity implements Persistable<String> {

    @Id
    @Column(name = "id")
    private String id;

    @Column(name = "fingerprint", nullable = false)
    private String fingerprint;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "status")
    private Integer status;

    @Column(name = "content_type")
    private String contentType;

    @Column(name = "location")
    private String location;

    @Column(name = "etag")
    private String etag;

    @JdbcTypeCode(SqlTypes.LONG32VARCHAR)
    @Column(name = "body", length = Integer.MAX_VALUE)   // sans longueur, MySQL attendrait TINYTEXT (255)
    private String body;

    /** Une nouvelle clé s'insère toujours (jamais de fusion avec une ligne existante : la clé primaire tranche). */
    @Transient
    private boolean isNew;

    protected IdempotencyKeyEntity() {
        // requis par JPA
    }

    public IdempotencyKeyEntity(String id, String fingerprint, Instant createdAt) {
        this.id = id;
        this.fingerprint = fingerprint;
        this.createdAt = createdAt;
        this.isNew = true;
    }

    public void complete(int status, String contentType, String location, String etag, String body) {
        this.status = status;
        this.contentType = contentType;
        this.location = location;
        this.etag = etag;
        this.body = body;
    }

    @PostLoad
    @PostPersist
    void stored() {
        isNew = false;
    }

    @Override
    public String getId() { return id; }

    @Override
    public boolean isNew() { return isNew; }

    public String fingerprint() { return fingerprint; }
    public Instant createdAt() { return createdAt; }
    public Integer status() { return status; }
    public String contentType() { return contentType; }
    public String location() { return location; }
    public String etag() { return etag; }
    public String body() { return body; }
}
