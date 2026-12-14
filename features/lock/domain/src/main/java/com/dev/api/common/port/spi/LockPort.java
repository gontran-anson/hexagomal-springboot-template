package com.dev.api.common.port.spi;

import java.time.Duration;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Port SPI (sortant) : verrou exclusif, partagé entre instances avec Redis ({@code app.lock.driver}).
 *
 * Cas typique — une tâche planifiée qui ne doit tourner que sur une instance par déclenchement : {@link #runOnce}.
 *
 * {@code lease} : durée maximale de détention. Si l'instance meurt, le verrou se libère seul après ce délai.
 * Choisir une valeur supérieure à la durée maximale du travail.
 */
public interface LockPort {

    /** Exécute {@code work} si le verrou est libre, sinon n'exécute rien et rend vide. */
    <T> Optional<T> tryWithLock(String key, Duration lease, Supplier<T> work);

    /** Attend le verrou au plus {@code wait}, puis exécute {@code work}. Délai dépassé → {@code ConflictException}. */
    <T> T withLock(String key, Duration lease, Duration wait, Supplier<T> work);

    /**
     * Tâche planifiée, une seule instance par déclenchement : exécute {@code work} si aucune instance ne l'a fait
     * depuis {@code hold}, et rend {@code false} sinon. Le verrou n'est <b>pas</b> rendu à la fin : il expire après
     * {@code hold}, pour qu'une instance dont l'horloge déclenche une seconde plus tard passe son tour.
     * {@code hold} : moins que l'intervalle entre deux déclenchements, plus que l'écart entre les horloges.
     * <pre>{@code
     * @Scheduled(cron = "0 0 3 * * *")
     * void purge() { locks.runOnce("job:purge", Duration.ofMinutes(10), service::purgeExpired); }
     * }</pre>
     */
    boolean runOnce(String key, Duration hold, Runnable work);
}
