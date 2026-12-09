package com.dev.api.account.port.spi;

import com.dev.api.account.model.Profile;
import com.dev.api.common.port.spi.CrudPersistencePort;

public interface ProfilePersistencePort extends CrudPersistencePort<Profile, String> {}
