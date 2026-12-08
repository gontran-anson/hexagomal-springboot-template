package com.dev.api.common.adapter.cache;

import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Niveau 2 de {@link TieredCache} : stockage partagé + bus d'invalidation, sur Redis. */
public final class RedisCacheLayer {

    private final StringRedisTemplate redis;
    private final RedisMessageListenerContainer listeners;
    private final JsonMapper json;
    private final String channel;

    public RedisCacheLayer(StringRedisTemplate redis, RedisMessageListenerContainer listeners, JsonMapper json, String channel) {
        this.redis = redis;
        this.listeners = listeners;
        this.json = json;
        this.channel = channel;
    }

    TieredCache.Entry get(String key) {
        String value = redis.opsForValue().get(key);
        return value == null ? null : json.readValue(value, TieredCache.Entry.class);
    }

    void set(String key, TieredCache.Entry entry, long ttlMillis) {
        redis.opsForValue().set(key, json.writeValueAsString(entry), Duration.ofMillis(Math.max(1, ttlMillis)));
    }

    void delete(String key) {
        redis.delete(key);
    }

    /** SCAN (jamais KEYS, qui bloque Redis) puis suppression par lots. */
    void deleteByPrefix(String prefix) {
        List<String> batch = new ArrayList<>();
        try (Cursor<String> keys = redis.scan(ScanOptions.scanOptions().match(prefix + "*").count(1000).build())) {
            while (keys.hasNext()) {
                batch.add(keys.next());
                if (batch.size() == 1000) {
                    redis.delete(batch);
                    batch.clear();
                }
            }
        }
        if (!batch.isEmpty()) redis.delete(batch);
    }

    void publish(String message) {
        redis.convertAndSend(channel, message);
    }

    void subscribe(Consumer<String> handler) {
        listeners.addMessageListener((message, pattern) -> handler.accept(new String(message.getBody(), StandardCharsets.UTF_8)),
                new ChannelTopic(channel));
    }
}
