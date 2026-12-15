package com.dev.api.common.model;

import java.time.Instant;

/**
 * Qui a créé et modifié un enregistrement, et quand : rempli par la base (AuditableEntity), lu par le domaine et l'API.
 * Les auteurs sont des ids de compte ({@code null} sans outil auth). {@link #NONE} : pas encore enregistré.
 */
public record Audit(Instant createdAt, String createdBy, Instant updatedAt, String updatedBy) {

    public static final Audit NONE = new Audit(null, null, null, null);
}
