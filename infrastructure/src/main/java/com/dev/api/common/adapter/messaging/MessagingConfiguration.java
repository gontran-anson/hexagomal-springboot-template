package com.dev.api.common.adapter.messaging;

import com.dev.api.common.port.api.MessageHandler;
import com.dev.api.common.port.spi.MessagePublisherPort;
import org.springframework.beans.factory.ListableBeanFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.util.Collection;
import java.util.Map;

/** Choix du {@link MessagePublisherPort} : {@code app.messaging.driver} = {@code memory} (défaut) | {@code rabbitmq}. */
@Configuration
public class MessagingConfiguration {

    @Bean
    @ConditionalOnProperty(name = "app.messaging.driver", havingValue = "memory", matchIfMissing = true)
    @SuppressWarnings({"rawtypes", "unchecked"})
    MessagePublisherPort memoryMessageBus(ListableBeanFactory beans, JsonMapper json) {
        return new InMemoryMessageBus(() -> (Collection) beans.getBeansOfType(MessageHandler.class).values(), json);
    }

    @Configuration
    @ConditionalOnProperty(name = "app.messaging.driver", havingValue = "rabbitmq")
    static class Rabbit {

        @Bean
        MessagePublisherPort rabbitMessagePublisher(RabbitTemplate rabbit, JsonMapper json,
                                                    @Value("${app.messaging.exchange:events}") String exchange) {
            return new RabbitMessagePublisher(rabbit, json, exchange);
        }

        @Bean
        @SuppressWarnings({"rawtypes", "unchecked"})
        RabbitMessageConsumers rabbitMessageConsumers(ConnectionFactory connections, AmqpAdmin admin, JsonMapper json,
                                                      ListableBeanFactory beans,
                                                      @Value("${app.messaging.exchange:events}") String exchange,
                                                      @Value("${app.messaging.group:${spring.application.name}}") String group) {
            Map handlers = beans.getBeansOfType(MessageHandler.class);
            return new RabbitMessageConsumers(connections, admin, json, exchange, group, handlers);
        }

        @Bean
        RabbitHealthProbe rabbitHealthProbe(ConnectionFactory connections) {
            return new RabbitHealthProbe(connections);
        }
    }
}
