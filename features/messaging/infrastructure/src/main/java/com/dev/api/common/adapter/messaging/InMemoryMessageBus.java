package com.dev.api.common.adapter.messaging;

import com.dev.api.common.port.api.MessageHandler;
import com.dev.api.common.port.spi.MessagePublisherPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.json.JsonMapper;

import java.util.Collection;
import java.util.function.Supplier;

/**
 * {@link MessagePublisherPort} en mémoire ({@code app.messaging.driver: memory}) : chaque message est livré
 * <b>tout de suite, dans le même fil</b>, aux {@link MessageHandler} dont le sujet correspond.
 *
 * Le message fait l'aller-retour JSON, comme avec RabbitMQ : un message non sérialisable casse ici aussi.
 * Une erreur d'un handler est journalisée, pas propagée à l'émetteur (comme avec RabbitMQ).
 */
public final class InMemoryMessageBus implements MessagePublisherPort {

    private static final Logger log = LoggerFactory.getLogger(InMemoryMessageBus.class);

    private final Supplier<Collection<MessageHandler<?>>> handlers;
    private final JsonMapper json;

    /** {@code handlers} est lu à chaque envoi : évite un cycle quand un handler publie lui-même. */
    public InMemoryMessageBus(Supplier<Collection<MessageHandler<?>>> handlers, JsonMapper json) {
        this.handlers = handlers;
        this.json = json;
    }

    @Override
    public void publish(String topic, Object message) {
        String body = json.writeValueAsString(message);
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
