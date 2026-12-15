package com.dev.api.account.controller;

import com.dev.api.account.model.Account;
import com.dev.api.account.port.api.AccountServicePort;
import com.dev.api.common.controller.ETags;
import com.dev.api.common.controller.PageResponse;
import com.dev.api.common.exception.BusinessRuleException;
import com.dev.api.common.exception.ConflictException;
import com.dev.api.common.exception.NotFoundException;
import com.dev.api.common.model.PageQuery;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.UUID;

/**
 * Les comptes.
 *
 * Gestion par un administrateur : création (la personne reçoit un e-mail pour choisir son mot de passe),
 * désactivation, suppression. Les droits d'un compte : {@code /accounts/{id}/access}.
 */
@RestController
@RequestMapping("/accounts")
public class AccountController {

    private final AccountServicePort accounts;

    public AccountController(AccountServicePort accounts) {
        this.accounts = accounts;
    }

    /**
     * Créer un compte.
     *
     * La personne reçoit un e-mail pour choisir son mot de passe (ou les actions demandées par Keycloak).
     *
     * @param request le compte
     * @return le compte créé
     * @throws ConflictException     cet e-mail a déjà un compte
     * @throws BusinessRuleException profil inconnu
     */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('account:write')")
    public ResponseEntity<AccountResponse> createAccount(@Valid @RequestBody AccountRequest request)
            throws ConflictException, BusinessRuleException {
        Account created = accounts.create(request.toCommand());
        return ResponseEntity.created(URI.create("/accounts/" + created.id())).body(AccountResponse.from(created));
    }

    /**
     * Lister les comptes, page par page.
     *
     * @param page numéro de page, à partir de 0. Ex. {@code 0}
     * @param size taille de page, de 1 à 100. Ex. {@code 20}
     * @param q    recherche : texte contenu dans l'e-mail ou le nom affiché (sans tenir compte de la casse). Ex. {@code alice}
     * @return la page demandée
     */
    @GetMapping
    @PreAuthorize("hasAuthority('account:read')")
    public PageResponse<AccountResponse> listAccounts(@RequestParam(defaultValue = "0") int page,
                                                      @RequestParam(defaultValue = "20") int size,
                                                      @RequestParam(required = false) String q) {
        return PageResponse.from(accounts.list(PageQuery.of(page, size).search(q, "email", "displayName")), AccountResponse::from);
    }

    /**
     * Lire un compte.
     *
     * @param id identifiant du compte. Ex. {@code 3f2a9c1e-8b7d-4e21-9a55-0c6f1d2b7e10}
     * @return le compte
     * @header ETag sa version, à renvoyer dans {@code If-Match} pour le modifier
     * @throws NotFoundException aucun compte avec cet identifiant
     */
    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('account:read')")
    public ResponseEntity<AccountResponse> getAccount(@PathVariable UUID id) throws NotFoundException {
        Account found = accounts.get(id);
        return ResponseEntity.ok().eTag(ETags.of(found.version())).body(AccountResponse.from(found));
    }

    /**
     * Modifier un compte.
     *
     * Le désactiver coupe aussitôt toutes ses sessions. Avec {@code If-Match} (l'{@code ETag} lu), refusé si le
     * compte a changé depuis.
     *
     * @param id      identifiant du compte. Ex. {@code 3f2a9c1e-8b7d-4e21-9a55-0c6f1d2b7e10}
     * @param ifMatch facultatif, recommandé : la version lue (en-tête {@code ETag}). Ex. {@code "0"}
     * @param request les nouvelles données
     * @return le compte modifié
     * @header ETag sa nouvelle version
     * @throws NotFoundException     aucun compte avec cet identifiant
     * @throws BusinessRuleException désactiver le dernier administrateur actif
     * @throws ConflictException     le compte a changé depuis la version {@code If-Match} (relire, puis réessayer)
     */
    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('account:write')")
    public ResponseEntity<AccountResponse> updateAccount(@PathVariable UUID id,
            @RequestHeader(value = "If-Match", required = false) String ifMatch,
            @Valid @RequestBody AccountUpdateRequest request) throws NotFoundException, BusinessRuleException, ConflictException {
        Account updated = accounts.update(id, request.toCommand(), ETags.version(ifMatch));
        return ResponseEntity.ok().eTag(ETags.of(updated.version())).body(AccountResponse.from(updated));
    }

    /**
     * Supprimer un compte.
     *
     * Suppression logique : le compte ne peut plus se connecter, ses données restent référencées.
     *
     * @param id identifiant du compte. Ex. {@code 3f2a9c1e-8b7d-4e21-9a55-0c6f1d2b7e10}
     * @return le compte est supprimé
     * @throws NotFoundException     aucun compte avec cet identifiant
     * @throws BusinessRuleException c'est le dernier administrateur actif
     */
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('account:write')")
    public void deleteAccount(@PathVariable UUID id) throws NotFoundException, BusinessRuleException {
        accounts.delete(id);
    }
}
