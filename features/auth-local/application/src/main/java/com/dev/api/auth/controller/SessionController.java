package com.dev.api.auth.controller;

import com.dev.api.auth.model.AuthenticatedAccount;
import com.dev.api.auth.port.api.LocalAuthServicePort;
import com.dev.api.common.exception.NotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Mes sessions.
 *
 * Les appareils connectés au compte, pour fermer celui qu'on ne reconnaît pas.
 */
@RestController
@RequestMapping("/me/sessions")
public class SessionController {

    private final LocalAuthServicePort auth;

    public SessionController(LocalAuthServicePort auth) {
        this.auth = auth;
    }

    /**
     * Lister mes sessions ouvertes.
     *
     * La plus récemment utilisée d'abord. Peu nombreuses : pas de pagination.
     *
     * @param me le compte connecté (jeton)
     * @return les sessions
     */
    @GetMapping
    public List<SessionResponse> listSessions(@AuthenticationPrincipal AuthenticatedAccount me) {
        return auth.sessions(me.id()).stream().map(s -> SessionResponse.from(s, me.sessionId())).toList();
    }

    /**
     * Fermer une de mes sessions.
     *
     * @param me le compte connecté (jeton)
     * @param id identifiant de la session. Ex. {@code 3f2a9c1e-8b7d-4e21-9a55-0c6f1d2b7e10}
     * @return session fermée
     * @throws NotFoundException aucune session ouverte avec cet identifiant
     */
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revokeSession(@AuthenticationPrincipal AuthenticatedAccount me, @PathVariable UUID id) throws NotFoundException {
        auth.revokeSession(me.id(), id);
    }
}
