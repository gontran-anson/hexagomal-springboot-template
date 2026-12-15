package com.dev.api.account.service;

import com.dev.api.common.model.Audit;
import com.dev.api.account.model.Profile;
import com.dev.api.account.model.Role;
import com.dev.api.account.port.api.AccessServicePort;
import com.dev.api.account.port.spi.ProfilePersistencePort;
import com.dev.api.account.port.spi.RolePersistencePort;
import com.dev.api.common.exception.BusinessRuleException;
import com.dev.api.common.exception.ConflictException;
import com.dev.api.common.exception.NotFoundException;
import com.dev.api.common.model.Page;
import com.dev.api.common.model.PageQuery;
import com.dev.api.common.port.spi.CachePort;

public final class AccessService implements AccessServicePort {

    private final ProfilePersistencePort profiles;
    private final RolePersistencePort roles;
    private final CachePort rolesCache;

    public AccessService(ProfilePersistencePort profiles, RolePersistencePort roles, CachePort cache) {
        this.profiles = profiles;
        this.roles = roles;
        this.rolesCache = cache.namespace(AccountService.ROLES_CACHE);
    }

    @Override
    public Profile createProfile(String code, ProfileCommand command) {
        if (profiles.existsById(code)) throw new ConflictException("profile already exists: " + code);
        return save(code, command, null, Audit.NONE);
    }

    @Override
    public Profile getProfile(String code) {
        return profiles.findById(code).orElseThrow(() -> new NotFoundException("Profile", code));
    }

    @Override
    public Page<Profile> listProfiles(PageQuery query) {
        return profiles.findAll(query);
    }

    @Override
    public Profile updateProfile(String code, ProfileCommand command, Long version) {
        Profile current = getProfile(code);
        if (version != null && !version.equals(current.version())) {
            throw new ConflictException("Profile " + code + " has changed: version " + current.version() + ", not " + version);
        }
        return save(code, command, current.version(), current.audit());
    }

    @Override
    public void deleteProfile(String code) {
        getProfile(code);
        if (Profile.ADMIN.equals(code)) throw new BusinessRuleException("the admin profile cannot be deleted");
        profiles.deleteById(code);
        rolesCache.clear();
    }

    @Override
    public Page<Role> listRoles(PageQuery query) {
        return roles.findAll(query);
    }

    private Profile save(String code, ProfileCommand command, Long version, Audit audit) {
        for (String role : command.roles()) {
            if (!roles.existsById(role)) throw new BusinessRuleException("unknown role: " + role);
        }
        Profile saved = profiles.save(new Profile(code, command.name(), command.roles(), version, audit));
        rolesCache.clear();                                 // les droits de tous ses comptes changent
        return saved;
    }
}
