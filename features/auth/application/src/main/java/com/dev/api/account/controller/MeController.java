package com.dev.api.account.controller;

import com.dev.api.account.port.api.AccountServicePort;
import com.dev.api.auth.model.AuthenticatedAccount;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Le compte connecté.
 *
 * Qui est connecté et avec quels droits : de quoi construire l'interface (menus, boutons).
 */
@RestController
@RequestMapping("/me")
public class MeController {

    private final AccountServicePort accounts;

    public MeController(AccountServicePort accounts) {
        this.accounts = accounts;
    }

    /**
     * Lire le compte connecté.
     *
     * @param me le compte connecté (jeton)
     * @return le compte et ses droits effectifs
     */
    @GetMapping
    public MeResponse getMe(@AuthenticationPrincipal AuthenticatedAccount me) {
        return MeResponse.from(accounts.get(me.id()), me.roles());
    }

    /**
     * Modifier le compte connecté.
     *
     * @param me      le compte connecté (jeton)
     * @param request les nouvelles données
     * @return le compte modifié
     */
    @PutMapping
    public MeResponse updateMe(@AuthenticationPrincipal AuthenticatedAccount me, @Valid @RequestBody MeRequest request) {
        return MeResponse.from(accounts.rename(me.id(), request.displayName()), me.roles());
    }
}
