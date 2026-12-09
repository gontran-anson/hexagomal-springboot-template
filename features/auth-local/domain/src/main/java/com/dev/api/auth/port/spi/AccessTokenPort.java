package com.dev.api.auth.port.spi;

import com.dev.api.account.model.Account;
import com.dev.api.auth.model.IssuedToken;

import java.util.UUID;

/**
 * Port SPI : les jetons d'accès des sessions locales, courts (minutes). {@code app.auth.token} : {@code jwt} (signé,
 * vérifié sans appel) ou {@code opaque} (aléatoire, connu du cache). L'adaptateur est aussi le {@code TokenVerifierPort}.
 */
public interface AccessTokenPort {

    IssuedToken issue(Account account, UUID sessionId);

    /** Session révoquée : ses jetons d'accès encore valides sont refusés dès maintenant. */
    void revokeSession(UUID sessionId);
}
