package com.dev.api.common.adapter.lock;

import com.dev.api.common.exception.ConflictException;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Contrat de {@link com.dev.api.common.port.spi.LockPort}, joué contre chaque driver. */
abstract class LockContractTest {

    protected abstract AbstractLock lock();

    @Test
    void lock_is_exclusive_while_held() {
        var inner = lock().tryWithLock("job", Duration.ofSeconds(10),
                () -> lock().tryWithLock("job", Duration.ofSeconds(10), () -> "inner"));

        assertThat(inner).contains(java.util.Optional.empty());
    }

    @Test
    void lock_is_released_after_work_even_on_error() {
        assertThatThrownBy(() -> lock().tryWithLock("job", Duration.ofSeconds(10), () -> {
            throw new IllegalStateException("boom");
        })).hasMessage("boom");

        assertThat(lock().tryWithLock("job", Duration.ofSeconds(10), () -> "ok")).contains("ok");
    }

    @Test
    void run_once_skips_the_other_instances_until_the_hold_expires() {
        var runs = new java.util.concurrent.atomic.AtomicInteger();

        assertThat(lock().runOnce("job:purge", Duration.ofSeconds(10), runs::incrementAndGet)).isTrue();
        assertThat(lock().runOnce("job:purge", Duration.ofSeconds(10), runs::incrementAndGet)).isFalse();

        assertThat(runs).hasValue(1);
    }

    @Test
    void different_keys_do_not_block_each_other() {
        var result = lock().tryWithLock("a", Duration.ofSeconds(10),
                () -> lock().tryWithLock("b", Duration.ofSeconds(10), () -> "b"));

        assertThat(result).contains(java.util.Optional.of("b"));
    }

    @Test
    void with_lock_times_out_with_conflict() {
        assertThat(lock().acquire("busy", "other", Duration.ofSeconds(10))).isTrue();

        assertThatThrownBy(() -> lock().withLock("busy", Duration.ofSeconds(10), Duration.ofMillis(200), () -> "x"))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void release_with_a_stale_token_does_not_free_the_new_holder() {
        assertThat(lock().acquire("k", "new-holder", Duration.ofSeconds(10))).isTrue();

        lock().release("k", "old-holder");

        assertThat(lock().acquire("k", "third", Duration.ofSeconds(10))).isFalse();
    }

    @Test
    void a_waiter_gets_the_lock_as_soon_as_it_is_released() throws Exception {
        assertThat(lock().acquire("k", "holder", Duration.ofSeconds(30))).isTrue();
        ExecutorService pool = Executors.newSingleThreadExecutor();
        Future<Long> waitedMillis = pool.submit(() -> {
            long start = System.nanoTime();
            lock().withLock("k", Duration.ofSeconds(30), Duration.ofSeconds(10), () -> "ok");
            return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        });
        Thread.sleep(300);

        lock().release("k", "holder");

        // Réveillé par la libération — ni par la fin du bail (30 s), ni par la fin de l'attente (10 s).
        assertThat(waitedMillis.get(5, TimeUnit.SECONDS)).isBetween(250L, 3000L);
        pool.shutdown();
    }
}
