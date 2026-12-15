package com.dev.api.common.model;

import java.time.Instant;
import java.util.UUID;

/**
 * Une ligne du journal des modifications : {@code action} ({@code CREATE}, {@code UPDATE}, {@code DELETE}) sur
 * l'enregistrement {@code entityId} de {@code entity} (la table), par {@code changedBy} (id de compte, ou {@code null}).
 * {@code changes} : les champs changés, en JSON ({@code {"name": ["avant", "après"]}}), ou {@code null}.
 */
public record Change(UUID id, String entity, String entityId, String action, String changes, String changedBy,
                     Instant changedAt) {
}
