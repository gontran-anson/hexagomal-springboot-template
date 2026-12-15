package com.dev.api.account.service;

import com.dev.api.account.model.Account;
import com.dev.api.account.model.AccountStatus;
import com.dev.api.account.model.EffectiveRoles;
import com.dev.api.account.model.Profile;
import com.dev.api.account.port.api.AccountServicePort;
import com.dev.api.account.port.spi.AccountPersistencePort;
import com.dev.api.account.port.spi.IdentityProviderPort;
import com.dev.api.account.port.spi.ProfilePersistencePort;
import com.dev.api.account.port.spi.RolePersistencePort;
import com.dev.api.common.exception.BusinessRuleException;
import com.dev.api.common.exception.ConflictException;
import com.dev.api.common.exception.NotFoundException;
import com.dev.api.common.model.Page;
import com.dev.api.common.model.PageQuery;
import com.dev.api.common.port.spi.CachePort;

import java.time.Duration;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

public final class AccountService implements AccountServicePort {

    /** Espace de cache des droits effectifs, vidé aussi par {@link AccessService} quand un profil change. */
    static final String ROLES_CACHE = "account-roles";
    private static final Duration ROLES_TTL = Duration.ofMinutes(5);

    private final AccountPersistencePort accounts;
    private final ProfilePersistencePort profiles;
    private final RolePersistencePort roles;
    private final IdentityProviderPort identity;
    private final CachePort rolesCache;

    public AccountService(AccountPersistencePort accounts, ProfilePersistencePort profiles, RolePersistencePort roles,
                          IdentityProviderPort identity, CachePort cache) {
        this.accounts = accounts;
        this.profiles = profiles;
        this.roles = roles;
        this.identity = identity;
        this.rolesCache = cache.namespace(ROLES_CACHE);
    }

    @Override
    public Account create(CreateCommand command) {
        String email = Account.normalizeEmail(command.email());
        if (accounts.findByEmail(email).isPresent()) throw new ConflictException("email already used: " + email);
        requireProfiles(command.profiles());
        Account account = accounts.save(Account.create(email, command.displayName(), null, false, command.profiles()));
        try {
            String externalId = identity.register(account);
            return externalId == null ? account : accounts.save(account.withExternalId(externalId));
        } catch (RuntimeException e) {
            accounts.deleteById(account.id());          // pas de compte sans connexion possible
            throw e;
        }
    }

    @Override
    public Account get(UUID id) {
        return accounts.findById(id).orElseThrow(() -> new NotFoundException("Account", id));
    }

    @Override
    public Page<Account> list(PageQuery query) {
        return accounts.findAll(query);
    }

    @Override
    public Account update(UUID id, UpdateCommand command, Long version) {
        Account account = get(id);
        if (version != null && !version.equals(account.version())) {
            throw new ConflictException("Account " + id + " has changed: version " + account.version() + ", not " + version);
        }
        Account updated = account.withIdentity(account.email(), command.displayName()).withStatus(command.status());
        if (updated.status() != account.status()) {
            if (updated.status() == AccountStatus.DISABLED) requireAnotherAdmin(account);
            identity.setEnabled(updated, updated.active());
        }
        return accounts.save(updated);
    }

    @Override
    public Account rename(UUID id, String displayName) {
        Account account = get(id);
        return accounts.save(account.withIdentity(account.email(), displayName));
    }

    @Override
    public void delete(UUID id) {
        Account account = get(id);
        requireAnotherAdmin(account);
        identity.setEnabled(account, false);
        accounts.deleteById(id);
        rolesCache.delete(id.toString());
    }

    @Override
    public Account updateAccess(UUID id, AccessCommand command) {
        Account account = get(id);
        requireProfiles(command.profiles());
        Set<String> overrides = new HashSet<>(command.grantedRoles());
        overrides.addAll(command.revokedRoles());
        for (String role : overrides) {
            if (!roles.existsById(role)) throw new BusinessRuleException("unknown role: " + role);
        }
        if (!command.profiles().contains(Profile.ADMIN)) requireAnotherAdmin(account);
        Account saved = accounts.save(account.withAccess(command.profiles(), command.grantedRoles(), command.revokedRoles()));
        rolesCache.delete(id.toString());
        return saved;
    }

    @Override
    public Set<String> rolesOf(UUID id) {
        return rolesCache.getOrSet(id.toString(), EffectiveRoles.class, ROLES_TTL, () -> new EffectiveRoles(
                accounts.findById(id).map(this::computeRoles).orElse(Set.of()))).codes();
    }

    @Override
    public Account ensureExists(String email, String displayName, Set<String> profiles) {
        return accounts.findByEmail(Account.normalizeEmail(email))
                .orElseGet(() -> accounts.save(Account.create(email, displayName, null, true, profiles)));
    }

    private Set<String> computeRoles(Account account) {
        Set<String> fromProfiles = new HashSet<>();
        for (String code : account.profiles()) profiles.findById(code).ifPresent(p -> fromProfiles.addAll(p.roles()));
        return account.effectiveRoles(fromProfiles);
    }

    private void requireProfiles(Set<String> codes) {
        for (String code : codes) {
            if (!profiles.existsById(code)) throw new BusinessRuleException("unknown profile: " + code);
        }
    }

    /** Un compte administrateur actif qui perd ce statut : il en faut un autre, sinon plus personne ne gère les accès. */
    private void requireAnotherAdmin(Account account) {
        if (account.active() && account.profiles().contains(Profile.ADMIN) && accounts.countActiveWithProfile(Profile.ADMIN) <= 1) {
            throw new BusinessRuleException("the last active administrator cannot lose that status");
        }
    }
}
