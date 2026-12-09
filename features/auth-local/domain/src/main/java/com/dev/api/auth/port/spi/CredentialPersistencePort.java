package com.dev.api.auth.port.spi;

import com.dev.api.auth.model.Credential;
import com.dev.api.common.port.spi.CrudPersistencePort;

import java.util.UUID;

/** Identifiant = celui du compte. */
public interface CredentialPersistencePort extends CrudPersistencePort<Credential, UUID> {}
