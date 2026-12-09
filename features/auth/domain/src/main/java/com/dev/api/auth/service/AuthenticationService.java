package com.dev.api.auth.service;

import com.dev.api.account.model.Account;
import com.dev.api.account.port.api.AccountServicePort;
import com.dev.api.account.port.spi.AccountPersistencePort;
import com.dev.api.auth.model.AuthenticatedAccount;
import com.dev.api.auth.model.VerifiedToken;
import com.dev.api.auth.port.api.AuthenticationServicePort;
import com.dev.api.auth.port.spi.TokenVerifierPort;
import com.dev.api.common.exception.ForbiddenException;
import com.dev.api.common.exception.UnauthorizedException;

import java.util.Objects;
import java.util.Set;

public final class AuthenticationService implements AuthenticationServicePort {

    private final TokenVerifierPort tokens;
    private final AccountPersistencePort accounts;
    private final AccountServicePort accountService;
    private final Set<String> defaultProfiles;

    public AuthenticationService(TokenVerifierPort tokens, AccountPersistencePort accounts, AccountServicePort accountService,
                                 Set<String> defaultProfiles) {
        this.tokens = tokens;
        this.accounts = accounts;
        this.accountService = accountService;
        this.defaultProfiles = Set.copyOf(defaultProfiles);
    }

    @Override
    public AuthenticatedAccount authenticate(String token) {
        VerifiedToken verified = tokens.verify(token).orElseThrow(() -> new UnauthorizedException("invalid or expired token"));
        Account account = verified.accountId() != null
                ? accounts.findById(verified.accountId()).orElseThrow(() -> new UnauthorizedException("unknown account"))
                : linkedAccount(verified);
        if (!account.active()) throw new ForbiddenException("account disabled");
        return new AuthenticatedAccount(account.id(), account.email(), account.displayName(),
                accountService.rolesOf(account.id()), verified.sessionId());
    }

    /**
     * Jeton externe : le compte lié à ce {@code sub} ; sinon, le compte de même e-mail <b>vérifié</b> (créé par un
     * admin avant la 1re connexion) est lié ; sinon un compte est créé avec les profils par défaut.
     */
    private Account linkedAccount(VerifiedToken token) {
        // ponytail: deux 1res requêtes simultanées d'un même inconnu peuvent créer deux comptes ; verrou (LockPort) si ça arrive.
        return accounts.findByExternalId(token.externalId())
                .map(account -> syncIdentity(account, token))
                .orElseGet(() -> {
                    Account byEmail = token.email() == null ? null : accounts.findByEmail(Account.normalizeEmail(token.email())).orElse(null);
                    if (byEmail == null) {
                        return accounts.save(Account.create(token.email(), token.displayName(), token.externalId(),
                                token.emailVerified(), defaultProfiles));
                    }
                    if (!token.emailVerified() || byEmail.externalId() != null) {
                        throw new ForbiddenException("this email belongs to another account: verify it or contact an administrator");
                    }
                    return accounts.save(byEmail.withExternalId(token.externalId()).withEmailVerified());
                });
    }

    /** L'e-mail ou le nom ont changé chez le fournisseur : on suit. */
    private Account syncIdentity(Account account, VerifiedToken token) {
        String email = token.email() == null ? account.email() : Account.normalizeEmail(token.email());
        String name = token.displayName() == null ? account.displayName() : token.displayName();
        if (Objects.equals(email, account.email()) && Objects.equals(name, account.displayName())) return account;
        return accounts.save(account.withIdentity(email, name));
    }
}
