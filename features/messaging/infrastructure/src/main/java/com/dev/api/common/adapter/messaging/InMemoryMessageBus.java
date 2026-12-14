package com.dev.api.common.adapter.messaging;

import com.dev.api.common.port.api.MessageHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.json.JsonMapper;

import java.util.Collection;
import java.util.function.Supplier;

/**
 * Envoi en mémoire ({@code app.messaging.driver: memory}) : l'{@link Outbox} livre chaque message, dans son fil,
 * aux {@link MessageHandler} du même processus dont le sujet correspond.
 *
 * Le message est relu depuis son JSON, comme avec RabbitMQ.
 * Une erreur d'un handler est journalisée, pas retentée (avec RabbitMQ, le message part dans la file {@code .dlq}).
 */
final class InMemoryMessageBus implements MessageSender {

    private static final Logger log = LoggerFactory.getLogger(InMemoryMessageBus.class);

    private final Supplier<Collection<MessageHandler<?>>> handlers;
    private final JsonMapper json;

    /** {@code handlers} est lu à chaque envoi : évite un cycle quand un handler publie lui-même. */
    InMemoryMessageBus(Supplier<Collection<MessageHandler<?>>> handlers, JsonMapper json) {
        this.handlers = handlers;
        this.json = json;
    }

    @Override
    public void send(String topic, String body) {
        for (MessageHandler<?> handler : handlers.get()) {
            if (TopicPattern.matches(handler.topic(), topic)) deliver(handler, topic, body);
        }
    }

    private <T> void deliver(MessageHandler<T> handler, String topic, String body) {
        try {
            handler.handle(json.readValue(body, handler.type()));
        } catch (RuntimeException e) {
            log.error("Message handler for '{}' failed on topic '{}'", handler.topic(), topic, e);
        }
    }
}
