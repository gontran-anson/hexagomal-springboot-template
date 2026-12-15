package com.dev.api.auth.service;

import com.dev.api.account.model.Account;
import com.dev.api.account.port.spi.AccountPersistencePort;
import com.dev.api.auth.model.AuthSession;
import com.dev.api.auth.model.ClientInfo;
import com.dev.api.auth.model.Credential;
import com.dev.api.auth.model.IssuedToken;
import com.dev.api.auth.model.LocalAuthSettings;
import com.dev.api.auth.model.OneTimeToken;
import com.dev.api.auth.model.RateCounter;
import com.dev.api.auth.model.Secrets;
import com.dev.api.auth.model.TokenPurpose;
import com.dev.api.auth.model.Tokens;
import com.dev.api.auth.model.TotpSetup;
import com.dev.api.auth.port.api.LocalAuthServicePort;
import com.dev.api.auth.port.spi.AccessTokenPort;
import com.dev.api.auth.port.spi.CredentialPersistencePort;
import com.dev.api.auth.port.spi.OneTimeTokenPersistencePort;
import com.dev.api.auth.port.spi.PasswordHasherPort;
import com.dev.api.auth.port.spi.SessionPersistencePort;
import com.dev.api.auth.port.spi.TotpPort;
import com.dev.api.common.exception.BusinessRuleException;
import com.dev.api.common.exception.ForbiddenException;
import com.dev.api.common.exception.NotFoundException;
import com.dev.api.common.exception.TooManyRequestsException;
import com.dev.api.common.exception.UnauthorizedException;
import com.dev.api.common.model.Mail;
import com.dev.api.common.model.Uuids;
import com.dev.api.common.port.spi.CachePort;
import com.dev.api.common.port.spi.MailPort;
import com.dev.api.common.port.spi.TransactionPort;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;

public final class LocalAuthService implements LocalAuthServicePort {

    private static final int RECOVERY_CODES = 10;
    private static final Duration RESET_COOLDOWN = Duration.ofMinutes(1);
    /** BCrypt ne lit que les 72 premiers octets : au-delà, deux mots de passe différents seraient égaux. */
    private static final int MAX_PASSWORD_BYTES = 72;

    private final LocalAuthSettings settings;
    private final AccountPersistencePort accounts;
    private final CredentialPersistencePort credentials;
    private final SessionPersistencePort sessions;
    private final OneTimeTokenPersistencePort oneTimeTokens;
    private final PasswordHasherPort hasher;
    private final AccessTokenPort accessTokens;
    private final TotpPort totp;
    private final MailPort mail;
    private final CachePort limits;
    private final TransactionPort transactions;
    private final Clock clock;
    /** Comparé quand l'e-mail est inconnu : la réponse prend le même temps, elle ne révèle pas qui a un compte. */
    private final String decoyHash;

    public LocalAuthService(LocalAuthSettings settings, AccountPersistencePort accounts, CredentialPersistencePort credentials,
                            SessionPersistencePort sessions, OneTimeTokenPersistencePort oneTimeTokens, PasswordHasherPort hasher,
                            AccessTokenPort accessTokens, TotpPort totp, MailPort mail, CachePort cache,
                            TransactionPort transactions, Clock clock) {
        this.settings = settings;
        this.accounts = accounts;
        this.credentials = credentials;
        this.sessions = sessions;
        this.oneTimeTokens = oneTimeTokens;
        this.hasher = hasher;
        this.accessTokens = accessTokens;
        this.totp = totp;
        this.mail = mail;
        this.limits = cache.namespace("auth-limits");
        this.transactions = transactions;
        this.clock = clock;
        this.decoyHash = hasher.hash(Secrets.random());
    }

    // ------------------------------------------------------------------------------------------------ inscription

    @Override
    public void register(RegisterCommand command, ClientInfo client) {
        if (!settings.registrationEnabled()) throw new ForbiddenException("registration is closed");
        throttle("register", client);
        String email = Account.normalizeEmail(command.email());
        checkPassword(command.password(), email);
        if (accounts.findByEmail(email).isPresent()) {
            mail.send(new Mail(email, "Vous avez déjà un compte", """
                    Bonjour,

                    Quelqu'un (vous, sans doute) a voulu créer un compte avec cette adresse, mais elle en a déjà un.
                    Mot de passe oublié ? Demandez-en un nouveau depuis la page de connexion.

                    Si ce n'était pas vous, ignorez ce message.
                    """));
            return;
        }
        Account account = transactions.inTransaction(() -> {
            Account created = accounts.save(Account.create(email, command.displayName(), null, false, settings.defaultProfiles()));
            credentials.save(Credential.of(created.id(), hasher.hash(command.password())));
            return created;
        });
        sendVerification(account);
    }

    @Override
    public void verifyEmail(String token) {
        OneTimeToken used = consume(token, TokenPurpose.VERIFY_EMAIL);
        accounts.findById(used.accountId()).ifPresent(account -> accounts.save(account.withEmailVerified()));
    }

    @Override
    public void resendVerification(String email, ClientInfo client) {
        throttle("resend", client);
        accounts.findByEmail(Account.normalizeEmail(email))
                .filter(account -> !account.emailVerified() && firstRequestInCooldown("resend:" + account.id()))
                .ifPresent(this::sendVerification);
    }

    // ------------------------------------------------------------------------------------------------ connexion

    @Override
    public Tokens login(LoginCommand command, ClientInfo client) {
        throttle("login", client);
        Instant now = clock.instant();
        Account account = accounts.findByEmail(Account.normalizeEmail(command.email())).orElse(null);
        Credential credential = account == null ? null : credentials.findById(account.id()).orElse(null);
        if (credential == null || credential.passwordHash() == null) {
            hasher.matches(command.password(), decoyHash);
            throw new UnauthorizedException("invalid credentials");
        }
        if (credential.lockedAt(now)) {
            throw new TooManyRequestsException("too many failed attempts", Duration.between(now, credential.lockedUntil()));
        }
        if (!hasher.matches(command.password(), credential.passwordHash())) {
            recordFailure(credential, now);
            throw new UnauthorizedException("invalid credentials");
        }
        if (credential.totpEnabled()) {
            if (command.totpCode() == null || command.totpCode().isBlank()) throw new UnauthorizedException("totp code required");
            Optional<Credential> checked = secondFactor(credential, command.totpCode(), now);
            if (checked.isEmpty()) {
                recordFailure(credential, now);
                throw new UnauthorizedException("invalid totp code");
            }
            credential = checked.get();
        }
        if (!account.active()) throw new ForbiddenException("account disabled");
        if (settings.requireVerifiedEmail() && !account.emailVerified()) throw new ForbiddenException("email not verified");
        credentials.save(credential.withFailures(0, null));
        return openSession(account, client, now);
    }

    @Override
    public Tokens refresh(String refreshToken, ClientInfo client) {
        Instant now = clock.instant();
        String hash = Secrets.sha256(refreshToken == null ? "" : refreshToken);
        Optional<AuthSession> found = sessions.findByRefreshHash(hash);
        if (found.isEmpty()) {
            // Un jeton déjà remplacé qui revient : copié par quelqu'un d'autre. La session entière tombe.
            // ponytail: deux renouvellements simultanés du même onglet déclenchent aussi la coupure ; délai de grâce si gênant.
            sessions.findByPreviousRefreshHash(hash).ifPresent(this::revoke);
            throw new UnauthorizedException("invalid refresh token");
        }
        AuthSession session = found.get();
        Account account = accounts.findById(session.accountId()).filter(Account::active).orElse(null);
        if (!session.expiresAt().isAfter(now) || account == null) {
            revoke(session);
            throw new UnauthorizedException("session expired");
        }
        String next = Secrets.random();
        AuthSession rotated = sessions.save(session.rotate(Secrets.sha256(next), now, expiry(session.startedAt(), now), client));
        IssuedToken access = accessTokens.issue(account, rotated.id());
        return new Tokens(rotated.id(), access.value(), access.expiresAt(), next, rotated.expiresAt());
    }

    @Override
    public void logout(UUID accountId, UUID sessionId) {
        if (sessionId == null) return;
        sessions.findById(sessionId).filter(s -> s.accountId().equals(accountId)).ifPresent(this::revoke);
    }

    @Override
    public void logoutEverywhere(UUID accountId) {
        revokeAllSessions(accountId);
    }

    @Override
    public List<AuthSession> sessions(UUID accountId) {
        Instant now = clock.instant();
        return sessions.findByAccount(accountId).stream().filter(s -> s.expiresAt().isAfter(now)).toList();
    }

    @Override
    public void revokeSession(UUID accountId, UUID sessionId) {
        AuthSession session = sessions.findById(sessionId).filter(s -> s.accountId().equals(accountId))
                .orElseThrow(() -> new NotFoundException("Session", sessionId));
        revoke(session);
    }

    @Override
    public void revokeAllSessions(UUID accountId) {
        sessions.findByAccount(accountId).forEach(this::revoke);
    }

    // ------------------------------------------------------------------------------------------------ mot de passe

    @Override
    public void requestPasswordReset(String email, ClientInfo client) {
        throttle("reset", client);
        accounts.findByEmail(Account.normalizeEmail(email))
                .filter(account -> account.active() && firstRequestInCooldown("reset:" + account.id()))
                .ifPresent(account -> {
                    String token = newToken(account, TokenPurpose.RESET_PASSWORD, settings.resetPasswordTtl());
                    mail.send(new Mail(account.email(), "Réinitialiser votre mot de passe", """
                            Bonjour,

                            Pour choisir un nouveau mot de passe, ouvrez ce lien (valable %s) :
                            %s

                            Si vous n'avez rien demandé, ignorez ce message : votre mot de passe ne change pas.
                            """.formatted(readable(settings.resetPasswordTtl()), link(settings.resetPasswordLink(), token))));
                });
    }

    @Override
    public void resetPassword(String token, String newPassword) {
        OneTimeToken used = consume(token, TokenPurpose.RESET_PASSWORD);
        Account account = accounts.findById(used.accountId()).orElseThrow(() -> new BusinessRuleException("invalid or expired link"));
        checkPassword(newPassword, account.email());
        String hash = hasher.hash(newPassword);
        transactions.inTransaction(() -> {
            Credential credential = credentials.findById(account.id()).orElse(Credential.of(account.id(), null));
            credentials.save(credential.withPassword(hash));
            if (!account.emailVerified()) accounts.save(account.withEmailVerified());   // le lien prouve l'adresse
            return null;
        });
        revokeAllSessions(account.id());
        notifyPasswordChanged(account);
    }

    @Override
    public void changePassword(UUID accountId, UUID currentSessionId, String currentPassword, String newPassword) {
        Account account = accounts.findById(accountId).orElseThrow(() -> new NotFoundException("Account", accountId));
        Credential credential = credentials.findById(accountId).orElseThrow(() -> new BusinessRuleException("no password to change"));
        if (credential.passwordHash() == null || !hasher.matches(currentPassword, credential.passwordHash())) {
            throw new BusinessRuleException("current password is incorrect");
        }
        checkPassword(newPassword, account.email());
        credentials.save(credential.withPassword(hasher.hash(newPassword)));
        sessions.findByAccount(accountId).stream().filter(s -> !s.id().equals(currentSessionId)).forEach(this::revoke);
        notifyPasswordChanged(account);
    }

    @Override
    public void invite(Account account) {
        if (credentials.findById(account.id()).isEmpty()) credentials.save(Credential.of(account.id(), null));
        String token = newToken(account, TokenPurpose.RESET_PASSWORD, settings.inviteTtl());
        mail.send(new Mail(account.email(), "Votre compte a été créé", """
                Bonjour,

                Un compte a été créé pour vous. Pour choisir votre mot de passe, ouvrez ce lien (valable %s) :
                %s
                """.formatted(readable(settings.inviteTtl()), link(settings.resetPasswordLink(), token))));
    }

    @Override
    public boolean setInitialPassword(UUID accountId, String password) {
        Credential credential = credentials.findById(accountId).orElse(Credential.of(accountId, null));
        if (credential.passwordHash() != null) return false;
        accounts.findById(accountId).ifPresent(account -> checkPassword(password, account.email()));
        credentials.save(credential.withPassword(hasher.hash(password)));
        return true;
    }

    // ------------------------------------------------------------------------------------------------ double authentification

    @Override
    public TotpSetup setupTotp(UUID accountId) {
        Account account = accounts.findById(accountId).orElseThrow(() -> new NotFoundException("Account", accountId));
        Credential credential = credentials.findById(accountId).orElseThrow(() -> new BusinessRuleException("set a password first"));
        if (credential.totpEnabled()) throw new BusinessRuleException("two-factor authentication is already enabled");
        String secret = totp.newSecret();
        credentials.save(credential.withTotp(secret, false, 0, List.of()));
        String label = encode(settings.totpIssuer() + ":" + account.email());
        return new TotpSetup(secret, "otpauth://totp/" + label + "?secret=" + secret + "&issuer=" + encode(settings.totpIssuer())
                + "&algorithm=SHA1&digits=6&period=30");
    }

    @Override
    public List<String> confirmTotp(UUID accountId, String code) {
        Credential credential = credentials.findById(accountId).filter(c -> c.totpSecret() != null && !c.totpEnabled())
                .orElseThrow(() -> new BusinessRuleException("start the two-factor setup first"));
        OptionalLong step = totp.matchingStep(credential.totpSecret(), code, clock.instant());
        if (step.isEmpty()) throw new BusinessRuleException("invalid code");
        List<String> codes = new ArrayList<>();
        List<String> hashes = new ArrayList<>();
        for (int i = 0; i < RECOVERY_CODES; i++) {
            String recovery = Secrets.code(5) + "-" + Secrets.code(5);
            codes.add(recovery);
            hashes.add(Secrets.sha256(recovery));
        }
        credentials.save(credential.withTotp(credential.totpSecret(), true, step.getAsLong(), hashes));
        return codes;
    }

    @Override
    public void disableTotp(UUID accountId, String password) {
        Credential credential = credentials.findById(accountId).orElseThrow(() -> new BusinessRuleException("no password"));
        if (credential.passwordHash() == null || !hasher.matches(password, credential.passwordHash())) {
            throw new BusinessRuleException("password is incorrect");
        }
        credentials.save(credential.withTotp(null, false, 0, List.of()));
    }

    /** Un code TOTP (jamais deux fois le même pas de temps : rejeu) ou un code de secours (consommé). */
    private Optional<Credential> secondFactor(Credential credential, String code, Instant now) {
        String trimmed = code.trim().toLowerCase(Locale.ROOT);
        if (trimmed.matches("\\d{6}")) {
            OptionalLong step = totp.matchingStep(credential.totpSecret(), trimmed, now);
            if (step.isEmpty() || step.getAsLong() <= credential.totpLastStep()) return Optional.empty();
            return Optional.of(credential.withTotp(credential.totpSecret(), true, step.getAsLong(), credential.recoveryCodes()));
        }
        List<String> remaining = new ArrayList<>(credential.recoveryCodes());
        if (!remaining.remove(Secrets.sha256(trimmed))) return Optional.empty();
        return Optional.of(credential.withTotp(credential.totpSecret(), true, credential.totpLastStep(), remaining));
    }

    // ------------------------------------------------------------------------------------------------ outils

    private Tokens openSession(Account account, ClientInfo client, Instant now) {
        String refresh = Secrets.random();
        AuthSession session = sessions.save(new AuthSession(Uuids.v7(), account.id(), Secrets.sha256(refresh), null,
                now, now, expiry(now, now), client.ip(), client.userAgent()));
        IssuedToken access = accessTokens.issue(account, session.id());
        return new Tokens(session.id(), access.value(), access.expiresAt(), refresh, session.expiresAt());
    }

    /** Glissante (chaque renouvellement la repousse), bornée par la durée maximale d'une session. */
    private Instant expiry(Instant startedAt, Instant now) {
        Instant sliding = now.plus(settings.refreshTokenTtl());
        Instant max = startedAt.plus(settings.sessionMaxAge());
        return sliding.isBefore(max) ? sliding : max;
    }

    private void revoke(AuthSession session) {
        sessions.deleteById(session.id());
        accessTokens.revokeSession(session.id());
    }

    private void recordFailure(Credential credential, Instant now) {
        int failures = credential.failedAttempts() + 1;
        credentials.save(failures >= settings.maxFailedAttempts()
                ? credential.withFailures(0, now.plus(settings.lockDuration()))
                : credential.withFailures(failures, null));
    }

    private void checkPassword(String password, String email) {
        if (password == null || password.length() < settings.passwordMinLength()) {
            throw new BusinessRuleException("password must have at least " + settings.passwordMinLength() + " characters");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            throw new BusinessRuleException("password is too long (" + MAX_PASSWORD_BYTES + " bytes max)");
        }
        if (password.equalsIgnoreCase(email) || password.chars().distinct().count() < 4) {
            throw new BusinessRuleException("password is too easy to guess");
        }
    }

    /** Par adresse IP et par action : {@code rateLimitPerMinute} requêtes par minute, puis 429. */
    private void throttle(String action, ClientInfo client) {
        // ponytail: lire puis écrire n'est pas atomique : sous forte concurrence la limite est approximative.
        Instant now = clock.instant();
        String key = action + ":" + client.ip();
        RateCounter counter = limits.get(key, RateCounter.class).filter(c -> c.until().isAfter(now))
                .orElse(new RateCounter(0, now.plus(Duration.ofMinutes(1))));
        if (counter.count() >= settings.rateLimitPerMinute()) {
            throw new TooManyRequestsException("too many requests", Duration.between(now, counter.until()));
        }
        limits.set(key, new RateCounter(counter.count() + 1, counter.until()), Duration.between(now, counter.until()));
    }

    /** Un e-mail par minute et par compte au plus : la boîte de quelqu'un ne peut pas être inondée. */
    private boolean firstRequestInCooldown(String key) {
        if (limits.get(key, Boolean.class).isPresent()) return false;
        limits.set(key, Boolean.TRUE, RESET_COOLDOWN);
        return true;
    }

    private void sendVerification(Account account) {
        String token = newToken(account, TokenPurpose.VERIFY_EMAIL, settings.verifyEmailTtl());
        mail.send(new Mail(account.email(), "Confirmez votre adresse e-mail", """
                Bonjour,

                Pour confirmer votre adresse, ouvrez ce lien (valable %s) :
                %s
                """.formatted(readable(settings.verifyEmailTtl()), link(settings.verifyEmailLink(), token))));
    }

    private void notifyPasswordChanged(Account account) {
        mail.send(new Mail(account.email(), "Votre mot de passe a été changé", """
                Bonjour,

                Le mot de passe de votre compte vient d'être changé, et vos autres sessions ont été fermées.
                Si ce n'était pas vous, réinitialisez-le tout de suite depuis la page de connexion.
                """));
    }

    private String newToken(Account account, TokenPurpose purpose, Duration ttl) {
        oneTimeTokens.deleteAllOf(account.id(), purpose);
        String token = Secrets.random();
        oneTimeTokens.save(new OneTimeToken(Uuids.v7(), account.id(), purpose, Secrets.sha256(token), clock.instant().plus(ttl)));
        return token;
    }

    private OneTimeToken consume(String token, TokenPurpose purpose) {
        OneTimeToken found = oneTimeTokens.findByTokenHash(Secrets.sha256(token == null ? "" : token))
                .filter(t -> t.purpose() == purpose)
                .orElseThrow(() -> new BusinessRuleException("invalid or expired link"));
        oneTimeTokens.deleteById(found.id());
        if (!found.expiresAt().isAfter(clock.instant())) throw new BusinessRuleException("invalid or expired link");
        return found;
    }

    private static String link(String template, String token) {
        return template.replace("{token}", token);
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static String readable(Duration duration) {
        if (duration.toDays() >= 1) return duration.toDays() + (duration.toDays() > 1 ? " jours" : " jour");
        if (duration.toHours() >= 1) return duration.toHours() + (duration.toHours() > 1 ? " heures" : " heure");
        return duration.toMinutes() + " minutes";
    }
}
