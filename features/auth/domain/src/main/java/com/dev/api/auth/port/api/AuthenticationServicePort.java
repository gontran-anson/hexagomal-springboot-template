package com.dev.api.auth.port.api;

import com.dev.api.auth.model.AuthenticatedAccount;

/** Port API appelé à chaque requête qui porte un jeton. */
public interface AuthenticationServicePort {

    /**
     * Le compte derrière ce jeton, avec ses droits. Jeton invalide, expiré ou révoqué → {@code UnauthorizedException} ;
     * compte désactivé → {@code ForbiddenException}. Jeton externe d'un inconnu → compte créé à la volée.
     */
    AuthenticatedAccount authenticate(String token);
}
