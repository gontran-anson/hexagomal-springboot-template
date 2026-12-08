package com.dev.api.common.exception;

/** La demande est bien formée mais viole une règle métier. → HTTP 422. */
public class BusinessRuleException extends DomainException {

    public BusinessRuleException(String message) {
        super(message);
    }
}
