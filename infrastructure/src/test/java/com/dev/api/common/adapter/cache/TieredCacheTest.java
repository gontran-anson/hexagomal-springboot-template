package com.dev.api.common.adapter.cache;

import com.dev.api.common.adapter.support.MutableClock;
import com.dev.api.common.model.CacheOptions;
import com.dev.api.common.port.spi.CachePort;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Cache en mémoire seule (L1) : fraîcheur, grâce, anti-ruée, espaces de noms. */
class TieredCacheTest {

    record Product(String name, int price) {}

    private final MutableClock clock = new MutableClock();
    private final CachePort cache = new TieredCache("test", JsonMapper.builder().build(), clock, 1000, null);
    private final AtomicInteger calls = new AtomicInteger();

    private Product load() {
        calls.incrementAndGet();
        return new Product("book", 10);
    }

    @Test
    void factory_runs_once_while_value_is_fresh() {
        cache.getOrSet("p:1", Product.class, Duration.ofMinutes(1), this::load);
        Product second = cache.getOrSet("p:1", Product.class, Duration.ofMinutes(1), this::load);

        assertThat(second).isEqualTo(new Product("book", 10));
        assertThat(calls).hasValue(1);
    }

    @Test
    void value_expires_after_ttl() {
        cache.getOrSet("p:1", Product.class, Duration.ofMinutes(1), this::load);
        clock.advance(Duration.ofMinutes(2));

        assertThat(cache.get("p:1", Product.class)).isEmpty();
        cache.getOrSet("p:1", Product.class, Duration.ofMinutes(1), this::load);
        assertThat(calls).hasValue(2);
    }

    @Test
    void grace_period_serves_stale_value_when_factory_fails() {
        CacheOptions options = CacheOptions.ttl(Duration.ofMinutes(1)).withGrace(Duration.ofHours(1));
        cache.getOrSet("p:1", Product.class, options, this::load);
        clock.advance(Duration.ofMinutes(5));

        Product stale = cache.getOrSet("p:1", Product.class, options, () -> {
            throw new IllegalStateException("database down");
        });

        assertThat(stale).isEqualTo(new Product("book", 10));
    }

    @Test
    void factory_error_propagates_without_grace() {
        cache.getOrSet("p:1", Product.class, Duration.ofMinutes(1), this::load);
        clock.advance(Duration.ofMinutes(5));

        assertThatThrownBy(() -> cache.getOrSet("p:1", Product.class, Duration.ofMinutes(1), () -> {
            throw new IllegalStateException("database down");
        })).hasMessage("database down");
    }

    @Test
    void concurrent_misses_run_the_factory_once() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(8);
        List<Future<Product>> results = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            results.add(pool.submit(() -> cache.getOrSet("hot", Product.class, Duration.ofMinutes(1), () -> {
                await(release);
                return load();
            })));
        }
        Thread.sleep(100); // les 8 fils sont en attente sur la même clé
        release.countDown();

        for (Future<Product> result : results) assertThat(result.get(5, TimeUnit.SECONDS)).isEqualTo(new Product("book", 10));
        assertThat(calls).hasValue(1);
        pool.shutdown();
    }

    @Test
    void delete_and_set() {
        cache.set("k", new Product("pen", 2), Duration.ofMinutes(1));
        assertThat(cache.get("k", Product.class)).contains(new Product("pen", 2));

        cache.delete("k");
        assertThat(cache.get("k", Product.class)).isEmpty();
    }

    @Test
    void clear_only_touches_its_namespace() {
        CachePort users = cache.namespace("users");
        CachePort products = cache.namespace("products");
        users.set("1", "alice", Duration.ofMinutes(1));
        products.set("1", "book", Duration.ofMinutes(1));

        users.clear();

        assertThat(users.get("1", String.class)).isEmpty();
        assertThat(products.get("1", String.class)).contains("book");
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
