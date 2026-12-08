package com.dev.api.common.port.spi;

import com.dev.api.common.model.CacheOptions;

import java.time.Duration;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Port SPI (sortant) : un cache clé → valeur, dans l'esprit de <a href="https://bentocache.dev">BentoCache</a>.
 *
 * Adaptateur fourni : {@code TieredCache} — niveau 1 en mémoire (par instance) + niveau 2 Redis (partagé)
 * + bus Redis qui invalide le niveau 1 des autres instances. Choix par {@code app.cache.driver} ({@code memory} | {@code redis}).
 *
 * <pre>{@code
 * User user = cache.getOrSet("user:" + id, User.class, Duration.ofMinutes(10), () -> users.findById(id).orElseThrow());
 * }</pre>
 *
 * Valeurs : sérialisées en JSON (niveau 2) — records et types simples. Pour une liste, l'envelopper dans un
 * record ({@code record UserList(List<User> items)}) : le type générique ne survit pas à la sérialisation.
 */
public interface CachePort {

    /**
     * La valeur en cache, sinon calculée par {@code factory}, mise en cache et rendue.
     * <ul>
     *   <li><b>Anti-ruée</b> : 100 appels simultanés sur une clé absente → {@code factory} appelée une seule fois (par instance).</li>
     *   <li><b>Grâce</b> : si {@code factory} échoue alors qu'une valeur expirée depuis moins de {@code options.grace()}
     *       existe, cette valeur périmée est rendue au lieu de l'erreur.</li>
     *   <li>Une {@code factory} qui rend {@code null} : rien n'est mis en cache, {@code null} est rendu.</li>
     * </ul>
     */
    <T> T getOrSet(String key, Class<T> type, CacheOptions options, Supplier<T> factory);

    default <T> T getOrSet(String key, Class<T> type, Duration ttl, Supplier<T> factory) {
        return getOrSet(key, type, CacheOptions.ttl(ttl), factory);
    }

    <T> Optional<T> get(String key, Class<T> type);

    void set(String key, Object value, CacheOptions options);

    default void set(String key, Object value, Duration ttl) {
        set(key, value, CacheOptions.ttl(ttl));
    }

    /** Supprime la clé sur tous les niveaux et toutes les instances. */
    void delete(String key);

    /** Vue préfixée : {@code cache.namespace("users").set("42", …)} écrit la clé {@code users:42}. */
    CachePort namespace(String namespace);

    /** Vide l'espace de noms courant (tout le cache de l'application pour la racine). */
    void clear();
}
