package com.dev.api.account.controller;

import com.dev.api.account.model.Account;
import com.dev.api.account.port.api.AccountServicePort;
import com.dev.api.common.exception.BusinessRuleException;
import com.dev.api.common.exception.NotFoundException;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Les droits d'un compte.
 *
 * Droits effectifs = rôles de ses profils + rôles ajoutés − rôles retirés. Pris en compte dès la requête suivante.
 */
@RestController
@RequestMapping("/accounts/{id}/access")
public class AccountAccessController {

    private final AccountServicePort accounts;

    public AccountAccessController(AccountServicePort accounts) {
        this.accounts = accounts;
    }

    /**
     * Lire les droits d'un compte.
     *
     * @param id identifiant du compte. Ex. {@code 3f2a9c1e-8b7d-4e21-9a55-0c6f1d2b7e10}
     * @return profils, rôles ajoutés et retirés, droits effectifs
     * @throws NotFoundException aucun compte avec cet identifiant
     */
    @GetMapping
    @PreAuthorize("hasAuthority('account:read')")
    public AccountAccessResponse getAccountAccess(@PathVariable UUID id) throws NotFoundException {
        return AccountAccessResponse.from(accounts.get(id), accounts.rolesOf(id));
    }

    /**
     * Remplacer les droits d'un compte.
     *
     * @param id      identifiant du compte. Ex. {@code 3f2a9c1e-8b7d-4e21-9a55-0c6f1d2b7e10}
     * @param request profils, rôles ajoutés et retirés
     * @return les droits modifiés
     * @throws NotFoundException     aucun compte avec cet identifiant
     * @throws BusinessRuleException profil ou rôle inconnu, ou retrait du profil admin au dernier administrateur
     */
    @PutMapping
    @PreAuthorize("hasAuthority('account:write')")
    public AccountAccessResponse updateAccountAccess(@PathVariable UUID id, @Valid @RequestBody AccountAccessRequest request)
            throws NotFoundException, BusinessRuleException {
        Account account = accounts.updateAccess(id, request.toCommand());
        return AccountAccessResponse.from(account, accounts.rolesOf(id));
    }
}
