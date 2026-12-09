package com.dev.api.account.port.spi;

import com.dev.api.account.model.Role;
import com.dev.api.common.port.spi.CrudPersistencePort;

public interface RolePersistencePort extends CrudPersistencePort<Role, String> {}
