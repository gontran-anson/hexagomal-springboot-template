package com.dev.api.common.adapter.cache;

import com.dev.api.common.port.spi.CachePort;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;

/**
 * Choix du {@link CachePort} : {@code app.cache.driver} = {@code memory} (défaut, L1 seul) | {@code redis} (L1 + L2 + bus).
 */
@Configuration
public class CacheConfiguration {

    @Bean
    @ConditionalOnProperty(name = "app.cache.driver", havingValue = "memory", matchIfMissing = true)
    CachePort memoryCache(JsonMapper json, @Value("${app.cache.prefix:${spring.application.name}:cache}") String prefix,
                          @Value("${app.cache.l1-max-size:10000}") long l1MaxSize) {
        return new TieredCache(prefix, json, Clock.systemUTC(), l1MaxSize, null);
    }

    @Bean
    @ConditionalOnProperty(name = "app.cache.driver", havingValue = "redis")
    CachePort redisCache(JsonMapper json, StringRedisTemplate redis, RedisMessageListenerContainer redisListeners,
                         @Value("${app.cache.prefix:${spring.application.name}:cache}") String prefix,
                         @Value("${app.cache.l1-max-size:10000}") long l1MaxSize) {
        RedisCacheLayer l2 = new RedisCacheLayer(redis, redisListeners, json, prefix + ":bus");
        return new TieredCache(prefix, json, Clock.systemUTC(), l1MaxSize, l2);
    }
}
