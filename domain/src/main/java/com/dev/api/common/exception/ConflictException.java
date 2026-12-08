package com.dev.api.common.exception;

/** L'opération entre en conflit avec l'état actuel (doublon, version périmée…). → HTTP 409. */
public class ConflictException extends DomainException {

    public ConflictException(String message) {
        super(message);
    }
}
