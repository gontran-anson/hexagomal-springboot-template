package com.dev.api.common.model;

import java.time.Duration;

/**
 * Durées de vie d'une entrée de cache.
 *
 * @param ttl   durée pendant laquelle la valeur est « fraîche »
 * @param grace durée supplémentaire pendant laquelle une valeur périmée peut encore être servie
 *              <b>si le recalcul échoue</b> (base en panne…). {@code ZERO} = pas de grâce.
 */
public record CacheOptions(Duration ttl, Duration grace) {

    public CacheOptions {
        if (ttl.isNegative() || ttl.isZero()) throw new IllegalArgumentException("ttl must be positive");
        if (grace.isNegative()) throw new IllegalArgumentException("grace must not be negative");
    }

    public static CacheOptions ttl(Duration ttl) {
        return new CacheOptions(ttl, Duration.ZERO);
    }

    public CacheOptions withGrace(Duration grace) {
        return new CacheOptions(ttl, grace);
    }
}
