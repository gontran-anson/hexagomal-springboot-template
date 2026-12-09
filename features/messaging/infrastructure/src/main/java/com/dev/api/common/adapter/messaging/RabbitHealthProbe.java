package com.dev.api.common.adapter.messaging;

import com.dev.api.common.port.spi.HealthProbePort;
import org.springframework.amqp.rabbit.connection.Connection;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;

/** Sonde {@code /health} : RabbitMQ accepte-t-il une connexion ouverte ? */
public final class RabbitHealthProbe implements HealthProbePort {

    private final ConnectionFactory connections;

    public RabbitHealthProbe(ConnectionFactory connections) {
        this.connections = connections;
    }

    @Override
    public String name() {
        return "rabbitmq";
    }

    @Override
    public void check() {
        try (Connection connection = connections.createConnection()) {
            if (!connection.isOpen()) throw new IllegalStateException("connection closed");
        }
    }
}
