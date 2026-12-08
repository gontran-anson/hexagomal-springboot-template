package com.dev.api.common.adapter.messaging;

import com.dev.api.common.port.api.MessageHandler;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer;
import org.springframework.context.SmartLifecycle;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Abonne chaque {@link MessageHandler} à RabbitMQ.
 *
 * Par handler : une file durable {@code <groupe>.<sujet>.<nomDuBean>} liée à l'exchange topic, et sa file
 * {@code .dlq}. Plusieurs instances du même service partagent la file (chaque message traité une fois) ;
 * un autre service (autre groupe) reçoit sa propre copie. Exception du handler = message rejeté vers la {@code .dlq}.
 */
public final class RabbitMessageConsumers implements SmartLifecycle {

    private final ConnectionFactory connections;
    private final AmqpAdmin admin;
    private final JsonMapper json;
    private final String exchange;
    private final String group;
    private final Map<String, MessageHandler<?>> handlers;
    private final List<SimpleMessageListenerContainer> containers = new ArrayList<>();

    public RabbitMessageConsumers(ConnectionFactory connections, AmqpAdmin admin, JsonMapper json, String exchange,
                                  String group, Map<String, MessageHandler<?>> handlersByBeanName) {
        this.connections = connections;
        this.admin = admin;
        this.json = json;
        this.exchange = exchange;
        this.group = group;
        this.handlers = handlersByBeanName;
    }

    @Override
    public synchronized void start() {
        TopicExchange topicExchange = new TopicExchange(exchange, true, false);
        admin.declareExchange(topicExchange);
        handlers.forEach((beanName, handler) -> {
            String name = group + "." + handler.topic() + "." + beanName;
            Queue dlq = QueueBuilder.durable(name + ".dlq").build();
            Queue queue = QueueBuilder.durable(name).deadLetterExchange("").deadLetterRoutingKey(dlq.getName()).build();
            admin.declareQueue(dlq);
            admin.declareQueue(queue);
            admin.declareBinding(BindingBuilder.bind(queue).to(topicExchange).with(handler.topic()));

            SimpleMessageListenerContainer container = new SimpleMessageListenerContainer(connections);
            container.setQueueNames(name);
            container.setDefaultRequeueRejected(false);
            container.setMessageListener(message -> dispatch(handler, message.getBody()));
            container.start();
            containers.add(container);
        });
    }

    private <T> void dispatch(MessageHandler<T> handler, byte[] body) {
        handler.handle(json.readValue(body, handler.type()));
    }

    @Override
    public synchronized void stop() {
        containers.forEach(SimpleMessageListenerContainer::stop);
        containers.clear();
    }

    @Override
    public synchronized boolean isRunning() {
        return !containers.isEmpty();
    }
}
