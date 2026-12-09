package com.dev.api.auth.controller;

import com.dev.api.auth.model.AuthenticatedAccount;
import com.dev.api.auth.port.api.LocalAuthServicePort;
import com.dev.api.common.exception.BusinessRuleException;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Mes identifiants.
 *
 * Mot de passe et double authentification (TOTP : Google Authenticator, Authy, 1Password…) du compte connecté.
 */
@RestController
@RequestMapping("/me")
public class CredentialController {

    private final LocalAuthServicePort auth;

    public CredentialController(LocalAuthServicePort auth) {
        this.auth = auth;
    }

    /**
     * Changer mon mot de passe.
     *
     * Les autres sessions du compte sont fermées ; celle-ci reste ouverte. Un e-mail prévient le titulaire.
     *
     * @param me      le compte connecté (jeton)
     * @param request mot de passe actuel et nouveau
     * @return mot de passe changé
     * @throws BusinessRuleException mot de passe actuel faux, ou nouveau trop faible
     */
    @PutMapping("/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changePassword(@AuthenticationPrincipal AuthenticatedAccount me, @Valid @RequestBody PasswordChangeRequest request)
            throws BusinessRuleException {
        auth.changePassword(me.id(), me.sessionId(), request.currentPassword(), request.newPassword());
    }

    /**
     * Préparer la double authentification.
     *
     * Rend le secret à enregistrer dans l'application d'authentification ; elle n'est active qu'après
     * confirmation par un premier code ({@code POST /me/totp/confirm}).
     *
     * @param me le compte connecté (jeton)
     * @return le secret et son URI {@code otpauth://} (QR code)
     * @throws BusinessRuleException déjà active
     */
    @PostMapping("/totp")
    public TotpSetupResponse setupTotp(@AuthenticationPrincipal AuthenticatedAccount me) throws BusinessRuleException {
        return TotpSetupResponse.from(auth.setupTotp(me.id()));
    }

    /**
     * Activer la double authentification.
     *
     * Avec un code de l'application : prouve qu'elle est bien enregistrée. Rend les codes de secours.
     *
     * @param me      le compte connecté (jeton)
     * @param request le code affiché par l'application
     * @return les codes de secours, montrés une seule fois
     * @throws BusinessRuleException code faux, ou préparation pas faite
     */
    @PostMapping("/totp/confirm")
    public RecoveryCodesResponse confirmTotp(@AuthenticationPrincipal AuthenticatedAccount me, @Valid @RequestBody TotpCodeRequest request)
            throws BusinessRuleException {
        return new RecoveryCodesResponse(auth.confirmTotp(me.id(), request.code()));
    }

    /**
     * Désactiver la double authentification.
     *
     * @param me      le compte connecté (jeton)
     * @param request le mot de passe, en confirmation
     * @return double authentification désactivée
     * @throws BusinessRuleException mot de passe faux
     */
    @PostMapping("/totp/disable")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void disableTotp(@AuthenticationPrincipal AuthenticatedAccount me, @Valid @RequestBody PasswordConfirmationRequest request)
            throws BusinessRuleException {
        auth.disableTotp(me.id(), request.password());
    }
}
