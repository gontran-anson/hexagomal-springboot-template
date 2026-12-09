package com.dev.api.common.exception;

/** L'appelant n'est pas identifié : identifiants faux, jeton absent, expiré ou révoqué. → HTTP 401. */
public class UnauthorizedException extends DomainException {

    public UnauthorizedException(String message) {
        super(message);
    }
}
