package com.dev.api.common.fake;

import com.dev.api.common.model.CacheOptions;
import com.dev.api.common.port.spi.CachePort;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/** Faux {@link CachePort} pour les tests unitaires du domaine : une map, l'expiration suit l'horloge donnée. */
public class InMemoryCache implements CachePort {

    private record Entry(Object value, Instant expiresAt) {}

    private final Map<String, Entry> store;
    private final String prefix;
    private final Clock clock;

    public InMemoryCache() {
        this(Clock.systemUTC());
    }

    public InMemoryCache(Clock clock) {
        this(new ConcurrentHashMap<>(), "", clock);
    }

    private InMemoryCache(Map<String, Entry> store, String prefix, Clock clock) {
        this.store = store;
        this.prefix = prefix;
        this.clock = clock;
    }

    @Override
    public <T> T getOrSet(String key, Class<T> type, CacheOptions options, Supplier<T> factory) {
        Optional<T> cached = get(key, type);
        if (cached.isPresent()) return cached.get();
        T value = factory.get();
        if (value != null) set(key, value, options);
        return value;
    }

    @Override
    public <T> Optional<T> get(String key, Class<T> type) {
        Entry entry = store.get(prefix + key);
        if (entry == null || !entry.expiresAt().isAfter(clock.instant())) return Optional.empty();
        return Optional.of(type.cast(entry.value()));
    }

    @Override
    public void set(String key, Object value, CacheOptions options) {
        store.put(prefix + key, new Entry(value, clock.instant().plus(options.ttl())));
    }

    @Override
    public void delete(String key) {
        store.remove(prefix + key);
    }

    @Override
    public CachePort namespace(String namespace) {
        return new InMemoryCache(store, prefix + namespace + ":", clock);
    }

    @Override
    public void clear() {
        store.keySet().removeIf(k -> k.startsWith(prefix));
    }
}
