package com.dev.api.account.controller;

import com.dev.api.account.model.Profile;
import com.dev.api.account.port.api.AccessServicePort;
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

/**
 * Les profils.
 *
 * Un profil groupe des rôles ; un compte reçoit des profils. Changer les rôles d'un profil change aussitôt
 * les droits de tous ses comptes. Le profil {@code admin} ne peut pas être supprimé.
 */
@RestController
@RequestMapping("/profiles")
public class ProfileController {

    private final AccessServicePort access;

    public ProfileController(AccessServicePort access) {
        this.access = access;
    }

    /**
     * Créer un profil.
     *
     * @param request le profil
     * @return le profil créé
     * @throws ConflictException     ce code existe déjà
     * @throws BusinessRuleException rôle inconnu
     */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('access:write')")
    public ResponseEntity<ProfileResponse> createProfile(@Valid @RequestBody ProfileCreationRequest request)
            throws ConflictException, BusinessRuleException {
        Profile created = access.createProfile(request.code(), request.withoutCode().toCommand());
        return ResponseEntity.created(URI.create("/profiles/" + created.code())).body(ProfileResponse.from(created));
    }

    /**
     * Lister les profils, page par page.
     *
     * @param page numéro de page, à partir de 0. Ex. {@code 0}
     * @param size taille de page, de 1 à 100. Ex. {@code 20}
     * @return la page demandée
     */
    @GetMapping
    @PreAuthorize("hasAuthority('access:read')")
    public PageResponse<ProfileResponse> listProfiles(@RequestParam(defaultValue = "0") int page,
                                                      @RequestParam(defaultValue = "20") int size) {
        return PageResponse.from(access.listProfiles(PageQuery.of(page, size)), ProfileResponse::from);
    }

    /**
     * Lire un profil.
     *
     * @param code code du profil. Ex. {@code editor}
     * @return le profil
     * @header ETag sa version, à renvoyer dans {@code If-Match} pour le modifier
     * @throws NotFoundException aucun profil avec ce code
     */
    @GetMapping("/{code}")
    @PreAuthorize("hasAuthority('access:read')")
    public ResponseEntity<ProfileResponse> getProfile(@PathVariable String code) throws NotFoundException {
        Profile found = access.getProfile(code);
        return ResponseEntity.ok().eTag(ETags.of(found.version())).body(ProfileResponse.from(found));
    }

    /**
     * Modifier un profil.
     *
     * Avec {@code If-Match} (l'{@code ETag} lu), refusé si le profil a changé depuis.
     *
     * @param code    code du profil. Ex. {@code editor}
     * @param ifMatch facultatif, recommandé : la version lue (en-tête {@code ETag}). Ex. {@code "0"}
     * @param request nom et rôles
     * @return le profil modifié
     * @header ETag sa nouvelle version
     * @throws NotFoundException     aucun profil avec ce code
     * @throws BusinessRuleException rôle inconnu
     * @throws ConflictException     le profil a changé depuis la version {@code If-Match} (relire, puis réessayer)
     */
    @PutMapping("/{code}")
    @PreAuthorize("hasAuthority('access:write')")
    public ResponseEntity<ProfileResponse> updateProfile(@PathVariable String code,
            @RequestHeader(value = "If-Match", required = false) String ifMatch,
            @Valid @RequestBody ProfileRequest request) throws NotFoundException, BusinessRuleException, ConflictException {
        Profile updated = access.updateProfile(code, request.toCommand(), ETags.version(ifMatch));
        return ResponseEntity.ok().eTag(ETags.of(updated.version())).body(ProfileResponse.from(updated));
    }

    /**
     * Supprimer un profil.
     *
     * Les comptes qui l'avaient perdent ses rôles.
     *
     * @param code code du profil. Ex. {@code editor}
     * @return le profil est supprimé
     * @throws NotFoundException     aucun profil avec ce code
     * @throws BusinessRuleException c'est le profil admin
     */
    @DeleteMapping("/{code}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('access:write')")
    public void deleteProfile(@PathVariable String code) throws NotFoundException, BusinessRuleException {
        access.deleteProfile(code);
    }
}
