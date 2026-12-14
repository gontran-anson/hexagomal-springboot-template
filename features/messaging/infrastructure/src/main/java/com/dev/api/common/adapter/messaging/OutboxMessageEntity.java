package com.dev.api.common.adapter.messaging;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** Message en attente d'envoi (table {@code outbox_messages}) : voir {@link Outbox}. */
@Entity
@Table(name = "outbox_messages")
class OutboxMessageEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @Column(name = "topic", nullable = false)
    private String topic;

    @Column(name = "payload", nullable = false, length = Outbox.MAX_PAYLOAD)
    private String payload;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /** Réservé par une instance jusqu'à cette date ; {@code null} = libre. */
    @Column(name = "claimed_until")
    private Instant claimedUntil;

    protected OutboxMessageEntity() {
        // requis par JPA
    }

    OutboxMessageEntity(String topic, String payload, Instant createdAt) {
        this.topic = topic;
        this.payload = payload;
        this.createdAt = createdAt;
    }

    UUID id() { return id; }
    String topic() { return topic; }
    String payload() { return payload; }
}
