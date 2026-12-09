package com.dev.api.auth.model;

import java.time.Instant;

/** Tentatives comptées jusqu'à {@code until} (limite de fréquence, en cache). */
public record RateCounter(int count, Instant until) {}
