package com.dev.api.account.fake;

import com.dev.api.common.model.Audit;
import com.dev.api.account.model.Account;
import com.dev.api.account.model.Profile;
import com.dev.api.account.model.Role;
import com.dev.api.account.port.spi.AccountPersistencePort;
import com.dev.api.account.port.spi.IdentityProviderPort;
import com.dev.api.account.port.spi.ProfilePersistencePort;
import com.dev.api.account.port.spi.RolePersistencePort;
import com.dev.api.common.exception.ConflictException;
import com.dev.api.common.fake.InMemoryCrudPersistence;
import com.dev.api.common.model.PageQuery;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Fakes des ports SPI des comptes, avec le catalogue de la migration (rôles account/access, profils admin et user). */
public final class InMemoryAccounts {

    private InMemoryAccounts() {}

    public static class Accounts extends InMemoryCrudPersistence<Account, UUID> implements AccountPersistencePort {
        public Accounts() { super(Account::id); }

        private List<Account> all() { return findAll(PageQuery.of(0, 100)).items(); }

        @Override public Optional<Account> findByEmail(String email) {
            return all().stream().filter(a -> a.email().equals(email)).findFirst();
        }

        @Override public Optional<Account> findByExternalId(String externalId) {
            return all().stream().filter(a -> externalId.equals(a.externalId())).findFirst();
        }

        @Override public long countActiveWithProfile(String profile) {
            return all().stream().filter(a -> a.active() && a.profiles().contains(profile)).count();
        }

        /** Comme la base : version périmée → 409 ; version augmentée à chaque enregistrement. */
        @Override public Account save(Account a) {
            Long current = findById(a.id()).map(Account::version).orElse(null);
            if (a.version() != null && !a.version().equals(current)) throw new ConflictException("Account " + a.id() + " has changed");
            return super.save(new Account(a.id(), a.email(), a.displayName(), a.status(), a.externalId(), a.emailVerified(),
                    a.profiles(), a.grantedRoles(), a.revokedRoles(), a.version() == null ? 0L : a.version() + 1, a.audit()));
        }
    }

    public static class Profiles extends InMemoryCrudPersistence<Profile, String> implements ProfilePersistencePort {
        public Profiles() {
            super(Profile::code);
            save(new Profile(Profile.ADMIN, "Administrateur", Set.of("account:read", "account:write", "access:read", "access:write"), null, Audit.NONE));
            save(new Profile("user", "Utilisateur", Set.of(), null, Audit.NONE));
        }

        /** Comme la base : version périmée → 409 ; version augmentée à chaque enregistrement. */
        @Override public Profile save(Profile p) {
            Long current = findById(p.code()).map(Profile::version).orElse(null);
            if (p.version() != null && !p.version().equals(current)) throw new ConflictException("Profile " + p.code() + " has changed");
            return super.save(new Profile(p.code(), p.name(), p.roles(), p.version() == null ? 0L : p.version() + 1, p.audit()));
        }
    }

    public static class Roles extends InMemoryCrudPersistence<Role, String> implements RolePersistencePort {
        public Roles() {
            super(Role::code);
            for (String code : List.of("account:read", "account:write", "access:read", "access:write", "post:read")) {
                save(new Role(code, code));
            }
        }
    }

    /** Retient ce qu'on lui demande ; {@code register} rend {@code "ext-" + email}. */
    public static class Identity implements IdentityProviderPort {
        public final List<String> calls = new ArrayList<>();
        public RuntimeException failure;

        @Override public String register(Account account) {
            calls.add("register " + account.email());
            if (failure != null) throw failure;
            return "ext-" + account.email();
        }

        @Override public void setEnabled(Account account, boolean enabled) {
            calls.add((enabled ? "enable " : "disable ") + account.email());
        }
    }
}
