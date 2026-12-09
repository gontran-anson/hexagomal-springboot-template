package com.dev.api.account.model;

import java.util.Set;

/** Droits effectifs d'un compte, tels que mis en cache. */
public record EffectiveRoles(Set<String> codes) {}
