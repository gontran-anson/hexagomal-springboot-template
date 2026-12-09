package com.dev.api.common.port.api;

/**
 * Port API (entrant) pour les <b>messages</b> : un message reçu (RabbitMQ, ou bus en mémoire) est une autre
 * façon d'entrer dans le domaine, comme une requête HTTP.
 *
 * Une implémentation déclarée en {@code @Bean} est automatiquement abonnée à son {@link #topic()} par le
 * driver de messagerie actif. Le message JSON est converti en {@link #type()} avant l'appel.
 * <pre>{@code
 * @Bean
 * MessageHandler<OrderPlaced> sendConfirmation(NotificationServicePort notifications) {
 *     return MessageHandler.of("order.placed", OrderPlaced.class, notifications::confirm);
 * }
 * }</pre>
 * Une exception levée par {@link #handle} = message rejeté (RabbitMQ : envoyé dans la file {@code .dlq}).
 */
public interface MessageHandler<T> {

    String topic();

    Class<T> type();

    void handle(T message);

    static <T> MessageHandler<T> of(String topic, Class<T> type, java.util.function.Consumer<T> handler) {
        return new MessageHandler<>() {
            public String topic() { return topic; }
            public Class<T> type() { return type; }
            public void handle(T message) { handler.accept(message); }
        };
    }
}
