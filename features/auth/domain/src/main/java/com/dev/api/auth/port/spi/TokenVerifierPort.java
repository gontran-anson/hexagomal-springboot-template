package com.dev.api.auth.port.spi;

import com.dev.api.auth.model.VerifiedToken;

import java.util.Optional;

/** Port SPI : ce jeton est-il valide (signature, expiration, révocation) ? Vide sinon. */
public interface TokenVerifierPort {

    Optional<VerifiedToken> verify(String token);
}
