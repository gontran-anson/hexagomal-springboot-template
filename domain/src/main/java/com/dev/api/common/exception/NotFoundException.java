package com.dev.api.common.exception;

/** La ressource demandée n'existe pas. → HTTP 404. */
public class NotFoundException extends DomainException {

    public NotFoundException(String resource, Object id) {
        super(resource + " " + id + " not found");
    }
}
