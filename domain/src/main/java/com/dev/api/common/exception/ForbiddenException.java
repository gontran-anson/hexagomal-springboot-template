package com.dev.api.common.exception;

/** L'appelant est identifié mais n'a pas le droit de faire cette opération. → HTTP 403. */
public class ForbiddenException extends DomainException {

    public ForbiddenException(String message) {
        super(message);
    }
}
