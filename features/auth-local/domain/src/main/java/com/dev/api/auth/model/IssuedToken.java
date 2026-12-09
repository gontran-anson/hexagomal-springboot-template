package com.dev.api.auth.model;

import java.time.Instant;

public record IssuedToken(String value, Instant expiresAt) {}
