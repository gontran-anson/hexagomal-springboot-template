package com.dev.api.common.adapter.redis;

import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

/**
 * Ce que partagent les drivers Redis (cache, verrous) : l'écoute pub/sub et la sonde {@code /health}.
 * Rien n'est créé — ni connexion tentée — si aucun outil n'utilise Redis.
 */
@Configuration
@ConditionalOnExpression("'${app.cache.driver:memory}' == 'redis' or '${app.lock.driver:memory}' == 'redis'")
public class RedisConfiguration {

    /** Une seule connexion d'écoute pour tous les abonnements (bus du cache, libération des verrous). */
    @Bean
    RedisMessageListenerContainer redisListeners(RedisConnectionFactory connections) {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connections);
        return container;
    }

    @Bean
    RedisHealthProbe redisHealthProbe(RedisConnectionFactory connections) {
        return new RedisHealthProbe(connections);
    }
}
