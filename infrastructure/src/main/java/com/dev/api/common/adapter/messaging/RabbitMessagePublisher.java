package com.dev.api.common.adapter.messaging;

import com.dev.api.common.port.spi.MessagePublisherPort;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import tools.jackson.databind.json.JsonMapper;

/** {@link MessagePublisherPort} RabbitMQ : message JSON persistant, publié sur l'exchange topic avec le sujet comme clé. */
public final class RabbitMessagePublisher implements MessagePublisherPort {

    private final RabbitTemplate rabbit;
    private final JsonMapper json;
    private final String exchange;

    public RabbitMessagePublisher(RabbitTemplate rabbit, JsonMapper json, String exchange) {
        this.rabbit = rabbit;
        this.json = json;
        this.exchange = exchange;
    }

    @Override
    public void publish(String topic, Object message) {
        rabbit.send(exchange, topic, MessageBuilder.withBody(json.writeValueAsBytes(message))
                .setContentType("application/json")
                .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                .build());
    }
}
