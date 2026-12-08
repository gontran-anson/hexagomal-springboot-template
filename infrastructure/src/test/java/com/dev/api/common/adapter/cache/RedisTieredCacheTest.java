package com.dev.api.common.adapter.cache;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;

/** Deux instances du service, un Redis : L2 partagé et invalidation des L1 par le bus. Ignoré sans Docker. */
@Testcontainers(disabledWithoutDocker = true)
class RedisTieredCacheTest {

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    private final List<AutoCloseable> resources = new ArrayList<>();
    private final JsonMapper json = JsonMapper.builder().build();
    private final String prefix = "test-" + UUID.randomUUID();
    private TieredCache instanceA;
    private TieredCache instanceB;

    @BeforeEach
    void setUp() throws Exception {
        instanceA = newInstance();
        instanceB = newInstance();
        Thread.sleep(300); // laisse aux abonnements pub/sub le temps de s'établir
    }

    @AfterEach
    void tearDown() throws Exception {
        for (AutoCloseable resource : resources) resource.close();
    }

    @Test
    void value_written_by_one_instance_is_read_by_the_other() {
        instanceA.set("k", "v1", Duration.ofMinutes(1));

        assertThat(instanceB.get("k", String.class)).contains("v1");
    }

    @Test
    void update_on_one_instance_invalidates_the_other_l1() {
        instanceA.set("k", "v1", Duration.ofMinutes(1));
        assertThat(instanceB.get("k", String.class)).contains("v1"); // désormais dans le L1 de B

        instanceA.set("k", "v2", Duration.ofMinutes(1));

        eventually(() -> instanceB.get("k", String.class).filter("v2"::equals).isPresent());
    }

    @Test
    void delete_and_clear_propagate() {
        instanceA.set("a", "1", Duration.ofMinutes(1));
        instanceA.namespace("ns").set("b", "2", Duration.ofMinutes(1));
        assertThat(instanceB.get("a", String.class)).isPresent();
        assertThat(instanceB.namespace("ns").get("b", String.class)).isPresent();

        instanceA.delete("a");
        instanceA.namespace("ns").clear();

        eventually(() -> instanceB.get("a", String.class).isEmpty());
        eventually(() -> instanceB.namespace("ns").get("b", String.class).isEmpty());
    }

    private TieredCache newInstance() {
        var connections = new LettuceConnectionFactory(REDIS.getHost(), REDIS.getMappedPort(6379));
        connections.afterPropertiesSet();
        connections.start();
        var listeners = new RedisMessageListenerContainer();
        listeners.setConnectionFactory(connections);
        listeners.afterPropertiesSet();
        listeners.start();
        resources.add(listeners::destroy);
        resources.add(connections::destroy);
        var layer = new RedisCacheLayer(new StringRedisTemplate(connections), listeners, json, prefix + ":bus");
        return new TieredCache(prefix, json, Clock.systemUTC(), 1000, layer);
    }

    private static void eventually(BooleanSupplier condition) {
        long deadline = System.currentTimeMillis() + 5000;
        while (!condition.getAsBoolean()) {
            assertThat(System.currentTimeMillis()).as("condition not met within 5s").isLessThan(deadline);
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
