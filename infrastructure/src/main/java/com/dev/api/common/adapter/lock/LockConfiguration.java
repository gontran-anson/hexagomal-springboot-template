package com.dev.api.common.adapter.lock;

import com.dev.api.common.port.spi.LockPort;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

import java.time.Clock;

/** Choix du {@link LockPort} : {@code app.lock.driver} = {@code memory} (défaut) | {@code redis}. */
@Configuration
public class LockConfiguration {

    @Bean
    @ConditionalOnProperty(name = "app.lock.driver", havingValue = "memory", matchIfMissing = true)
    LockPort memoryLock() {
        return new InMemoryLock(Clock.systemUTC());
    }

    @Bean
    @ConditionalOnProperty(name = "app.lock.driver", havingValue = "redis")
    LockPort redisLock(StringRedisTemplate redis, RedisMessageListenerContainer redisListeners,
                       @Value("${app.lock.prefix:${spring.application.name}:lock}") String prefix) {
        return new RedisLock(redis, redisListeners, prefix);
    }
}
