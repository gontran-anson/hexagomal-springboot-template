package com.dev.api.common.adapter.lock;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers(disabledWithoutDocker = true)
class RedisLockTest extends LockContractTest {

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    private static LettuceConnectionFactory connections;
    private static RedisMessageListenerContainer listeners;
    private final RedisLock lock = new RedisLock(new StringRedisTemplate(connections), listeners, "test-" + UUID.randomUUID());

    @BeforeAll
    static void connect() {
        connections = new LettuceConnectionFactory(REDIS.getHost(), REDIS.getMappedPort(6379));
        connections.afterPropertiesSet();
        connections.start();
        listeners = new RedisMessageListenerContainer();
        listeners.setConnectionFactory(connections);
        listeners.afterPropertiesSet();
        listeners.start();
    }

    @AfterAll
    static void disconnect() throws Exception {
        listeners.destroy();
        connections.destroy();
    }

    @Override
    protected AbstractLock lock() {
        return lock;
    }

    @Test
    void lease_expires_in_redis() throws InterruptedException {
        assertThat(lock.acquire("k", "crashed", Duration.ofMillis(100))).isTrue();
        Thread.sleep(200);

        assertThat(lock.acquire("k", "next", Duration.ofSeconds(10))).isTrue();
    }
}
