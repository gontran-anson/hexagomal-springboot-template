package com.dev.api.common.exception;

import java.time.Duration;

/** Trop de tentatives : réessayer après {@code retryAfter}. → HTTP 429 + en-tête {@code Retry-After}. */
public class TooManyRequestsException extends DomainException {

    private final Duration retryAfter;

    public TooManyRequestsException(String message, Duration retryAfter) {
        super(message);
        this.retryAfter = retryAfter;
    }

    public Duration retryAfter() {
        return retryAfter;
    }
}
