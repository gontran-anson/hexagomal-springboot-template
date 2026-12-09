package com.dev.api.common.adapter.lock;

import com.dev.api.common.adapter.support.MutableClock;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class InMemoryLockTest extends LockContractTest {

    private final MutableClock clock = new MutableClock();
    private final InMemoryLock lock = new InMemoryLock(clock);

    @Override
    protected AbstractLock lock() {
        return lock;
    }

    @Test
    void expired_lease_can_be_taken_over() {
        assertThat(lock.acquire("k", "crashed", Duration.ofSeconds(10))).isTrue();
        clock.advance(Duration.ofSeconds(11));

        assertThat(lock.acquire("k", "next", Duration.ofSeconds(10))).isTrue();
    }
}
