package com.dev.api.common.adapter.lock;

import com.dev.api.common.exception.ConflictException;
import com.dev.api.common.port.spi.LockPort;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

/**
 * Logique commune des verrous. Un driver fournit « prendre », « rendre », « durée restante du bail »,
 * et appelle {@link #released} quand il apprend qu'un verrou vient d'être rendu.
 *
 * Attente dans {@link #withLock} : on dort jusqu'à la <b>notification de libération</b> (pas de sondage), ou au
 * plus jusqu'à la fin du bail du détenteur — s'il a planté, son verrou expire sans notification.
 */
abstract class AbstractLock implements LockPort {

    /** Un signal par clé attendue, complété à la prochaine libération de cette clé. */
    private final ConcurrentHashMap<String, CompletableFuture<Void>> releases = new ConcurrentHashMap<>();

    /** Prend le verrou s'il est libre (ou expiré). {@code token} identifie le détenteur. */
    protected abstract boolean acquire(String key, String token, Duration lease);

    /**
     * Rend le verrou <b>seulement</b> si {@code token} le détient encore (sinon : bail expiré, repris par un autre),
     * puis fait en sorte que {@link #released} soit appelé (directement, ou via Redis pour toutes les instances).
     */
    protected abstract void release(String key, String token);

    /** Temps restant avant expiration du verrou en place, en ms ; 0 s'il est libre. */
    protected abstract long remainingLeaseMillis(String key);

    /** À appeler quand {@code key} vient d'être rendu : réveille ceux qui l'attendent. */
    protected final void released(String key) {
        CompletableFuture<Void> signal = releases.remove(key);
        if (signal != null) signal.complete(null);
    }

    @Override
    public <T> Optional<T> tryWithLock(String key, Duration lease, Supplier<T> work) {
        String token = UUID.randomUUID().toString();
        if (!acquire(key, token, lease)) return Optional.empty();
        try {
            return Optional.ofNullable(work.get());
        } finally {
            release(key, token);
        }
    }

    @Override
    public boolean runOnce(String key, Duration hold, Runnable work) {
        if (!acquire(key, UUID.randomUUID().toString(), hold)) return false;
        work.run();
        return true;
    }

    @Override
    public <T> T withLock(String key, Duration lease, Duration wait, Supplier<T> work) {
        String token = UUID.randomUUID().toString();
        long deadline = System.nanoTime() + wait.toNanos();
        while (true) {
            // Le signal est pris AVANT la tentative : une libération entre l'échec et l'attente n'est pas perdue.
            CompletableFuture<Void> signal = releases.computeIfAbsent(key, k -> new CompletableFuture<>());
            if (acquire(key, token, lease)) break;
            long remaining = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
            if (remaining <= 0) throw new ConflictException("resource busy: " + key);
            awaitSignal(signal, Math.min(remaining, Math.max(1, remainingLeaseMillis(key))), key);
        }
        try {
            return work.get();
        } finally {
            release(key, token);
        }
    }

    private static void awaitSignal(CompletableFuture<Void> signal, long millis, String key) {
        try {
            signal.get(millis, TimeUnit.MILLISECONDS);
        } catch (TimeoutException | ExecutionException e) {
            // fin du bail ou du délai : on retente, la boucle décide
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ConflictException("interrupted while waiting for lock: " + key);
        }
    }
}
