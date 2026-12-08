package com.dev.api.common.model;

import java.time.Duration;
import java.time.Instant;

/** Depuis quand le processus tourne, et depuis combien de temps. */
public record Uptime(Instant startedAt, Duration duration) {
}
