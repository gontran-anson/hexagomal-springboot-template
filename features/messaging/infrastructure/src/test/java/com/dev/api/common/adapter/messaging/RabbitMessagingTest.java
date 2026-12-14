package com.dev.api.common.adapter.messaging;

import com.dev.api.common.port.api.MessageHandler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.rabbitmq.RabbitMQContainer;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** Publication et consommation réelles, et rejet vers la file {@code .dlq}. Ignoré sans Docker. */
@Testcontainers(disabledWithoutDocker = true)
class RabbitMessagingTest {

    record OrderPlaced(String orderId, int amount) {}

    @Container
    static final RabbitMQContainer RABBIT = new RabbitMQContainer("rabbitmq:4-alpine");

    private final JsonMapper json = JsonMapper.builder().build();
    private final String exchange = "test-" + UUID.randomUUID();
    private CachingConnectionFactory connections;
    private RabbitMessageConsumers consumers;

    @AfterEach
    void tearDown() {
        if (consumers != null) consumers.stop();
        if (connections != null) connections.destroy();
    }

    private RabbitMessageSender start(Map<String, MessageHandler<?>> handlers) {
        connections = new CachingConnectionFactory(RABBIT.getHost(), RABBIT.getAmqpPort());
        connections.setUsername(RABBIT.getAdminUsername());
        connections.setPassword(RABBIT.getAdminPassword());
        connections.setPublisherConfirmType(CachingConnectionFactory.ConfirmType.SIMPLE);
        consumers = new RabbitMessageConsumers(connections, new RabbitAdmin(connections), json, exchange, "svc", handlers);
        consumers.start();
        return new RabbitMessageSender(new RabbitTemplate(connections), exchange);
    }

    @Test
    void published_message_reaches_the_matching_handler() throws Exception {
        var received = new LinkedBlockingQueue<OrderPlaced>();
        var sender = start(Map.of("onOrder", MessageHandler.of("order.*", OrderPlaced.class, received::add)));

        sender.send("order.placed", json.writeValueAsString(new OrderPlaced("o-1", 42)));

        assertThat(received.poll(10, TimeUnit.SECONDS)).isEqualTo(new OrderPlaced("o-1", 42));
    }

    @Test
    void failing_handler_sends_the_message_to_the_dead_letter_queue() {
        var sender = start(Map.of("broken", MessageHandler.of("order.placed", OrderPlaced.class, m -> {
            throw new IllegalStateException("boom");
        })));

        sender.send("order.placed", json.writeValueAsString(new OrderPlaced("o-2", 7)));

        Message dead = new RabbitTemplate(connections).receive("svc.order.placed.broken.dlq", 10_000);
        assertThat(dead).isNotNull();
        assertThat(json.readValue(dead.getBody(), OrderPlaced.class)).isEqualTo(new OrderPlaced("o-2", 7));
    }
}
