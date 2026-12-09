package com.dev.api.common.port.spi;

import java.time.Duration;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Port SPI (sortant) : verrou exclusif, partagé entre instances avec Redis ({@code app.lock.driver}).
 *
 * Cas typique — une tâche planifiée qui ne doit tourner que sur une instance :
 * <pre>{@code
 * locks.tryWithLock("job:purge", Duration.ofMinutes(5), () -> purge());   // les autres instances passent leur tour
 * }</pre>
 *
 * {@code lease} : durée maximale de détention. Si l'instance meurt, le verrou se libère seul après ce délai.
 * Choisir une valeur supérieure à la durée maximale du travail.
 */
public interface LockPort {

    /** Exécute {@code work} si le verrou est libre, sinon n'exécute rien et rend vide. */
    <T> Optional<T> tryWithLock(String key, Duration lease, Supplier<T> work);

    /** Attend le verrou au plus {@code wait}, puis exécute {@code work}. Délai dépassé → {@code ConflictException}. */
    <T> T withLock(String key, Duration lease, Duration wait, Supplier<T> work);
}
