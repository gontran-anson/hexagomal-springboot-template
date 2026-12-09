package com.dev.api.common.port.spi;

/**
 * Port SPI (sortant) : publier un message vers les autres services (ou ce service lui-même).
 *
 * Drivers ({@code app.messaging.driver}) : {@code memory} (même processus, synchrone — dev et tests) ou
 * {@code rabbitmq} (exchange topic, file durable par abonné, file {@code .dlq} pour les rejets).
 * La réception passe par {@link com.dev.api.common.port.api.MessageHandler}.
 *
 * <pre>{@code
 * messages.publish("order.placed", new OrderPlaced(order.id(), order.amount()));
 * }</pre>
 * Le message est sérialisé en JSON : un record de types simples.
 */
public interface MessagePublisherPort {

    void publish(String topic, Object message);
}
