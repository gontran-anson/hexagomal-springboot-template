package com.dev.api.auth.port.spi;

import java.time.Instant;
import java.util.OptionalLong;

/** Codes à usage unique basés sur le temps (TOTP, RFC 6238 : 6 chiffres, 30 s), ceux des applications d'authentification. */
public interface TotpPort {

    /** Nouveau secret, en base32. */
    String newSecret();

    /** Le pas de temps où {@code code} est valide (± 1 pas de tolérance), vide s'il ne l'est pas. */
    OptionalLong matchingStep(String secret, String code, Instant now);
}
