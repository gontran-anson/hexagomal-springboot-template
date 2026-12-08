package com.dev.api.common.adapter.redis;

import com.dev.api.common.port.spi.HealthProbePort;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;

/** Sonde {@code /health} : Redis répond-il ? Active dès que le cache ou les verrous utilisent Redis. */
public final class RedisHealthProbe implements HealthProbePort {

    private final RedisConnectionFactory connections;

    public RedisHealthProbe(RedisConnectionFactory connections) {
        this.connections = connections;
    }

    @Override
    public String name() {
        return "redis";
    }

    @Override
    public void check() {
        try (RedisConnection connection = connections.getConnection()) {
            connection.ping();
        }
    }
}
