package com.dev.api.common.model;

import java.time.Instant;

/**
 * Métadonnées d'un objet stocké.
 *
 * @param contentType type MIME retenu par le stockage ({@code application/octet-stream} s'il n'en connaît pas)
 * @param lastModified date de dernière écriture, ou {@code null} si le stockage ne la donne pas
 */
public record ObjectInfo(String key, long size, String contentType, Instant lastModified) {
}
