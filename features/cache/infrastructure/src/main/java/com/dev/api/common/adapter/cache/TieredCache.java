package com.dev.api.common.adapter.cache;

import com.dev.api.common.model.CacheOptions;
import com.dev.api.common.port.spi.CachePort;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Expiry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * {@link CachePort} à deux niveaux, dans l'esprit de BentoCache :
 * <ul>
 *   <li><b>L1</b> — mémoire de l'instance (Caffeine, taille bornée) : lecture en nanosecondes ;</li>
 *   <li><b>L2</b> — Redis, partagé entre instances (optionnel : {@code app.cache.driver: redis}) ;</li>
 *   <li><b>bus</b> — Redis pub/sub : quand une instance écrit ou supprime une clé, les autres jettent leur copie L1.</li>
 * </ul>
 * Plus : anti-ruée (une seule {@code factory} par clé et par instance à la fois) et période de grâce
 * (valeur périmée servie si le recalcul échoue). Voir {@link CachePort} pour le contrat.
 */
public final class TieredCache implements CachePort {

    private static final Logger log = LoggerFactory.getLogger(TieredCache.class);

    /** Une entrée : la valeur en JSON, la fin de sa fraîcheur, la fin de sa grâce (epoch ms). */
    public record Entry(String json, long freshUntil, long graceUntil) {}

    /** État partagé par la racine et tous ses espaces de noms. */
    private record Core(JsonMapper json, Clock clock, Cache<String, Entry> l1, RedisCacheLayer l2,
                        ConcurrentHashMap<String, CompletableFuture<Object>> inflight, String instanceId) {}

    private final Core core;
    private final String prefix;

    /**
     * @param rootPrefix préfixe de toutes les clés (ex. {@code api:cache}) : isole ce service dans un Redis partagé
     * @param l2         {@code null} = cache en mémoire seule (une instance, ou dev/tests)
     */
    public TieredCache(String rootPrefix, JsonMapper json, Clock clock, long l1MaxSize, RedisCacheLayer l2) {
        // ponytail: L1 stocke du JSON (désérialisé à chaque lecture) — pas de partage d'objets mutables entre
        // appelants, au prix d'un parsing. Stocker l'objet si un profil montre que c'est un goulot.
        Cache<String, Entry> l1 = Caffeine.newBuilder()
                .maximumSize(l1MaxSize)
                .ticker(() -> TimeUnit.MILLISECONDS.toNanos(clock.millis()))
                .expireAfter(new Expiry<String, Entry>() {
                    public long expireAfterCreate(String key, Entry entry, long now) {
                        return untilGraceEnds(entry);
                    }

                    public long expireAfterUpdate(String key, Entry entry, long now, long current) {
                        return untilGraceEnds(entry);
                    }

                    public long expireAfterRead(String key, Entry entry, long now, long current) {
                        return current;
                    }

                    private long untilGraceEnds(Entry entry) {
                        return TimeUnit.MILLISECONDS.toNanos(Math.max(0, entry.graceUntil() - clock.millis()));
                    }
                })
                .build();
        this.core = new Core(json, clock, l1, l2, new ConcurrentHashMap<>(), UUID.randomUUID().toString());
        this.prefix = rootPrefix;
        if (l2 != null) l2.subscribe(this::onBusMessage);
    }

    private TieredCache(Core core, String prefix) {
        this.core = core;
        this.prefix = prefix;
    }

    @Override
    public <T> T getOrSet(String key, Class<T> type, CacheOptions options, Supplier<T> factory) {
        String fullKey = fullKey(key);
        Entry known = lookup(fullKey);
        if (known != null && now() < known.freshUntil()) return read(known, type);

        CompletableFuture<Object> mine = new CompletableFuture<>();
        CompletableFuture<Object> running = core.inflight().putIfAbsent(fullKey, mine);
        if (running != null) return type.cast(await(running));

        try {
            // Une autre instance (ou un autre fil juste avant nous) a pu remplir la clé entre-temps.
            Entry again = lookup(fullKey);
            if (again != null && now() < again.freshUntil()) {
                T value = read(again, type);
                mine.complete(value);
                return value;
            }

            T value;
            try {
                value = factory.get();
            } catch (RuntimeException e) {
                if (known != null && now() < known.graceUntil()) {
                    log.warn("Cache factory failed for '{}', serving stale value (grace period): {}", fullKey, e.toString());
                    T stale = read(known, type);
                    mine.complete(stale);
                    return stale;
                }
                mine.completeExceptionally(e);
                throw e;
            }
            if (value != null) store(fullKey, value, options);
            mine.complete(value);
            return value;
        } finally {
            core.inflight().remove(fullKey, mine);
        }
    }

    @Override
    public <T> Optional<T> get(String key, Class<T> type) {
        Entry entry = lookup(fullKey(key));
        return entry != null && now() < entry.freshUntil() ? Optional.of(read(entry, type)) : Optional.empty();
    }

    @Override
    public void set(String key, Object value, CacheOptions options) {
        store(fullKey(key), value, options);
    }

    @Override
    public void delete(String key) {
        String fullKey = fullKey(key);
        core.l1().invalidate(fullKey);
        if (core.l2() != null) {
            core.l2().delete(fullKey);
            core.l2().publish(core.instanceId() + " D " + fullKey);
        }
    }

    @Override
    public CachePort namespace(String namespace) {
        return new TieredCache(core, fullKey(namespace));
    }

    @Override
    public void clear() {
        String keyPrefix = prefix + ":";
        evictLocal(keyPrefix);
        if (core.l2() != null) {
            core.l2().deleteByPrefix(keyPrefix);
            core.l2().publish(core.instanceId() + " C " + keyPrefix);
        }
    }

    // ------------------------------------------------------------------------------------------------

    private void store(String fullKey, Object value, CacheOptions options) {
        long now = now();
        long freshUntil = now + options.ttl().toMillis();
        Entry entry = new Entry(core.json().writeValueAsString(value), freshUntil, freshUntil + options.grace().toMillis());
        core.l1().put(fullKey, entry);
        if (core.l2() != null) {
            core.l2().set(fullKey, entry, entry.graceUntil() - now);
            core.l2().publish(core.instanceId() + " D " + fullKey);
        }
    }

    /** L1, puis L2 (qui réalimente L1). {@code null} si absent ou au-delà de la grâce. */
    private Entry lookup(String fullKey) {
        Entry entry = core.l1().getIfPresent(fullKey);
        if (entry == null && core.l2() != null) {
            entry = core.l2().get(fullKey);
            if (entry != null) core.l1().put(fullKey, entry);
        }
        return entry != null && now() < entry.graceUntil() ? entry : null;
    }

    /** Message du bus d'une autre instance : {@code "<instance> D <clé>"} ou {@code "<instance> C <préfixe>"}. */
    void onBusMessage(String message) {
        String[] parts = message.split(" ", 3);
        if (parts.length != 3 || parts[0].equals(core.instanceId())) return;
        if (parts[1].equals("D")) core.l1().invalidate(parts[2]);
        else if (parts[1].equals("C")) evictLocal(parts[2]);
    }

    private void evictLocal(String keyPrefix) {
        core.l1().asMap().keySet().removeIf(k -> k.startsWith(keyPrefix));
    }

    private <T> T read(Entry entry, Class<T> type) {
        return core.json().readValue(entry.json(), type);
    }

    private String fullKey(String key) {
        if (key == null || key.isBlank()) throw new IllegalArgumentException("cache key must not be blank");
        return prefix + ":" + key;
    }

    private long now() {
        return core.clock().millis();
    }

    private static Object await(CompletableFuture<Object> running) {
        try {
            return running.join();
        } catch (CompletionException e) {
            if (e.getCause() instanceof RuntimeException cause) throw cause;
            throw e;
        }
    }
}
