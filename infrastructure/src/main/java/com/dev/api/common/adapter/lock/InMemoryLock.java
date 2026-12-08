package com.dev.api.common.adapter.lock;

import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;

/** {@link com.dev.api.common.port.spi.LockPort} limité à l'instance ({@code app.lock.driver: memory}) : dev, tests, instance unique. */
public final class InMemoryLock extends AbstractLock {

    private record Holder(String token, long expiresAt) {}

    private final ConcurrentHashMap<String, Holder> locks = new ConcurrentHashMap<>();
    private final Clock clock;

    public InMemoryLock(Clock clock) {
        this.clock = clock;
    }

    @Override
    protected boolean acquire(String key, String token, Duration lease) {
        long now = clock.millis();
        Holder mine = new Holder(token, now + lease.toMillis());
        return locks.compute(key, (k, current) -> current == null || current.expiresAt() <= now ? mine : current) == mine;
    }

    @Override
    protected void release(String key, String token) {
        boolean[] freed = {false};
        locks.computeIfPresent(key, (k, current) -> {
            if (!current.token().equals(token)) return current;
            freed[0] = true;
            return null;
        });
        if (freed[0]) released(key);
    }

    @Override
    protected long remainingLeaseMillis(String key) {
        Holder holder = locks.get(key);
        return holder == null ? 0 : Math.max(0, holder.expiresAt() - clock.millis());
    }
}
