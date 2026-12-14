package com.dev.api.common.adapter.messaging;

import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import java.nio.charset.StandardCharsets;

/**
 * Envoi RabbitMQ : message JSON persistant, publié sur l'exchange topic avec le sujet comme clé,
 * puis attente de l'accusé du broker (publisher confirms, {@code spring.rabbitmq.publisher-confirm-type: simple}) :
 * sans accusé, une exception, et l'outbox garde le message.
 */
final class RabbitMessageSender implements MessageSender {

    private static final long CONFIRM_TIMEOUT_MS = 10_000;

    private final RabbitTemplate rabbit;
    private final String exchange;

    RabbitMessageSender(RabbitTemplate rabbit, String exchange) {
        this.rabbit = rabbit;
        this.exchange = exchange;
    }

    @Override
    public void send(String topic, String json) {
        var message = MessageBuilder.withBody(json.getBytes(StandardCharsets.UTF_8))
                .setContentType("application/json")
                .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                .build();
        rabbit.invoke(channel -> {
            channel.send(exchange, topic, message);
            channel.waitForConfirmsOrDie(CONFIRM_TIMEOUT_MS);
            return null;
        });
    }
}
