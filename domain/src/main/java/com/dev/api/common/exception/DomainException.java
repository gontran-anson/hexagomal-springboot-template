package com.dev.api.common.exception;

/**
 * Racine des exceptions métier. Le domaine dit <b>ce qui ne va pas</b> ; c'est l'adaptateur entrant
 * ({@code ApiExceptionHandler}) qui décide du code HTTP. Le domaine ne connaît pas HTTP.
 */
public abstract class DomainException extends RuntimeException {

    protected DomainException(String message) {
        super(message);
    }
}
