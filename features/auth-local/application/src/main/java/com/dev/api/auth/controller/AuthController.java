package com.dev.api.auth.controller;

import com.dev.api.auth.model.AuthenticatedAccount;
import com.dev.api.auth.model.ClientInfo;
import com.dev.api.auth.model.Tokens;
import com.dev.api.auth.port.api.LocalAuthServicePort;
import com.dev.api.common.exception.BusinessRuleException;
import com.dev.api.common.exception.ForbiddenException;
import com.dev.api.common.exception.TooManyRequestsException;
import com.dev.api.common.exception.UnauthorizedException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.Instant;

/**
 * Connexion.
 *
 * Inscription, connexion, renouvellement, déconnexion, confirmation de l'adresse e-mail, mot de passe oublié.
 * Une connexion ouvre une **session** : un jeton d'accès court (`Authorization: Bearer …`) et un jeton de
 * renouvellement, à usage unique, qui donne une nouvelle paire avant expiration. Les réponses ne disent jamais
 * si une adresse a un compte. Trop de requêtes depuis une même adresse IP → 429.
 */
@RestController
@RequestMapping("/auth")
public class AuthController {

    private final LocalAuthServicePort auth;
    private final AuthCookies cookies;

    public AuthController(LocalAuthServicePort auth, AuthCookies cookies) {
        this.auth = auth;
        this.cookies = cookies;
    }

    /**
     * S'inscrire.
     *
     * Un lien de confirmation part par e-mail ; la connexion est possible une fois l'adresse confirmée. Si
     * l'adresse a déjà un compte, la réponse est la même (son titulaire est prévenu par e-mail).
     *
     * @param request l'inscription
     * @param http    la requête HTTP (adresse du client)
     * @return inscription prise en compte
     * @throws BusinessRuleException     mot de passe trop faible
     * @throws ForbiddenException        inscription fermée ({@code app.auth.local.registration-enabled})
     * @throws TooManyRequestsException  trop de requêtes depuis cette adresse
     */
    @PostMapping("/register")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void registerAccount(@Valid @RequestBody RegistrationRequest request, HttpServletRequest http)
            throws BusinessRuleException, ForbiddenException, TooManyRequestsException {
        auth.register(new LocalAuthServicePort.RegisterCommand(request.email(), request.password(), request.displayName()), client(http));
    }

    /**
     * Se connecter.
     *
     * Ouvre une session. Double authentification active : sans {@code totpCode}, la réponse est 401
     * {@code totp code required} ; renvoyer alors la même requête avec le code.
     *
     * @param request les identifiants
     * @param http    la requête HTTP (adresse du client)
     * @return les jetons de la nouvelle session
     * @throws UnauthorizedException    identifiants faux, code TOTP manquant ou faux
     * @throws ForbiddenException       compte désactivé ou adresse e-mail pas encore confirmée
     * @throws TooManyRequestsException trop d'échecs (compte bloqué un moment) ou de requêtes
     */
    @PostMapping("/login")
    public ResponseEntity<TokenResponse> createSession(@Valid @RequestBody LoginRequest request, HttpServletRequest http)
            throws UnauthorizedException, ForbiddenException, TooManyRequestsException {
        Tokens tokens = auth.login(new LocalAuthServicePort.LoginCommand(request.email(), request.password(), request.totpCode()), client(http));
        return withTokens(tokens);
    }

    /**
     * Renouveler les jetons.
     *
     * Le jeton de renouvellement ne sert qu'une fois : la réponse en donne un nouveau. Un ancien jeton présenté
     * une 2e fois signale un vol : toute la session est fermée.
     *
     * @param request le jeton de renouvellement (en mode cookie : corps vide, il est lu dans le cookie)
     * @param http    la requête HTTP (adresse du client, cookie)
     * @return les nouveaux jetons
     * @throws UnauthorizedException jeton invalide, déjà utilisé, ou session expirée
     */
    @PostMapping("/refresh")
    public ResponseEntity<TokenResponse> refreshSession(@Valid @RequestBody(required = false) RefreshRequest request,
                                                        HttpServletRequest http) throws UnauthorizedException {
        String token = request != null && request.refreshToken() != null
                ? request.refreshToken()
                : cookies.read(http, cookies.refreshName()).orElse(null);
        return withTokens(auth.refresh(token, client(http)));
    }

    /**
     * Se déconnecter.
     *
     * Ferme la session de ce jeton : ses jetons ne valent plus rien, sur toutes les instances de l'API.
     *
     * @param me le compte connecté (jeton)
     * @return session fermée
     */
    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public ResponseEntity<Void> deleteSession(@AuthenticationPrincipal AuthenticatedAccount me) {
        auth.logout(me.id(), me.sessionId());
        return withoutTokens();
    }

    /**
     * Se déconnecter partout.
     *
     * Ferme toutes les sessions du compte (tous les appareils).
     *
     * @param me le compte connecté (jeton)
     * @return sessions fermées
     */
    @PostMapping("/logout-all")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public ResponseEntity<Void> deleteAllSessions(@AuthenticationPrincipal AuthenticatedAccount me) {
        auth.logoutEverywhere(me.id());
        return withoutTokens();
    }

    /**
     * Confirmer son adresse e-mail.
     *
     * Avec le jeton du lien reçu à l'inscription. Un lien ne sert qu'une fois.
     *
     * @param request le jeton du lien
     * @return adresse confirmée
     * @throws BusinessRuleException lien invalide, déjà utilisé ou expiré
     */
    @PostMapping("/verify-email")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void verifyEmail(@Valid @RequestBody LinkTokenRequest request) throws BusinessRuleException {
        auth.verifyEmail(request.token());
    }

    /**
     * Renvoyer l'e-mail de confirmation.
     *
     * Même réponse que l'adresse ait un compte ou non ; un envoi par minute au plus.
     *
     * @param request l'adresse
     * @param http    la requête HTTP (adresse du client)
     * @return demande prise en compte
     * @throws TooManyRequestsException trop de requêtes depuis cette adresse
     */
    @PostMapping("/resend-verification")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void resendVerificationEmail(@Valid @RequestBody EmailRequest request, HttpServletRequest http)
            throws TooManyRequestsException {
        auth.resendVerification(request.email(), client(http));
    }

    /**
     * Demander un nouveau mot de passe.
     *
     * Un lien part par e-mail si l'adresse a un compte. Même réponse sinon ; un envoi par minute au plus.
     *
     * @param request l'adresse
     * @param http    la requête HTTP (adresse du client)
     * @return demande prise en compte
     * @throws TooManyRequestsException trop de requêtes depuis cette adresse
     */
    @PostMapping("/forgot-password")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void requestPasswordReset(@Valid @RequestBody EmailRequest request, HttpServletRequest http)
            throws TooManyRequestsException {
        auth.requestPasswordReset(request.email(), client(http));
    }

    /**
     * Choisir un nouveau mot de passe.
     *
     * Avec le jeton du lien reçu (mot de passe oublié, ou invitation d'un compte créé par un administrateur).
     * Toutes les sessions du compte sont fermées.
     *
     * @param request le jeton du lien et le nouveau mot de passe
     * @return mot de passe changé
     * @throws BusinessRuleException lien invalide, déjà utilisé ou expiré ; mot de passe trop faible
     */
    @PostMapping("/reset-password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resetPassword(@Valid @RequestBody PasswordResetRequest request) throws BusinessRuleException {
        auth.resetPassword(request.token(), request.password());
    }

    private ResponseEntity<TokenResponse> withTokens(Tokens tokens) {
        ResponseEntity.BodyBuilder response = ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "no-store");
        if (cookies.enabled()) {
            response.header(HttpHeaders.SET_COOKIE, cookies.access(tokens.accessToken(), until(tokens.accessTokenExpiresAt())).toString());
            response.header(HttpHeaders.SET_COOKIE, cookies.refresh(tokens.refreshToken(), until(tokens.refreshTokenExpiresAt())).toString());
        }
        return response.body(TokenResponse.from(tokens, cookies.enabled()));
    }

    private ResponseEntity<Void> withoutTokens() {
        ResponseEntity.HeadersBuilder<?> response = ResponseEntity.noContent();
        if (cookies.enabled()) {
            for (ResponseCookie cookie : cookies.cleared()) response.header(HttpHeaders.SET_COOKIE, cookie.toString());
        }
        return response.build();
    }

    private static Duration until(Instant instant) {
        return Duration.between(Instant.now(), instant);
    }

    // Derrière un proxy : server.forward-headers-strategy=framework pour que getRemoteAddr soit l'adresse du client.
    static ClientInfo client(HttpServletRequest http) {
        return new ClientInfo(http.getRemoteAddr(), http.getHeader(HttpHeaders.USER_AGENT));
    }
}
