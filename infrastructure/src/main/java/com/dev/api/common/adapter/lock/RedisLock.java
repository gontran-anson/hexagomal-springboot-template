package com.dev.api.common.adapter.lock;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * {@link com.dev.api.common.port.spi.LockPort} partagé entre instances, sur Redis ({@code app.lock.driver: redis}).
 *
 * <ul>
 *   <li>Prise : {@code SET key token NX PX lease} (atomique).</li>
 *   <li>Libération : script Lua qui ne supprime la clé que si elle porte encore <b>notre</b> jeton — sinon on
 *       libérerait le verrou d'une autre instance après expiration du nôtre — puis publie la clé sur
 *       {@code <préfixe>:released}.</li>
 *   <li>Attente : chaque instance écoute ce canal ; un {@code withLock} en attente est réveillé dès la
 *       libération, où qu'elle ait lieu.</li>
 * </ul>
 */
public final class RedisLock extends AbstractLock {

    private static final DefaultRedisScript<Long> RELEASE = new DefaultRedisScript<>("""
            if redis.call('get', KEYS[1]) == ARGV[1] then
              redis.call('del', KEYS[1])
              redis.call('publish', ARGV[2], KEYS[1])
              return 1
            end
            return 0""", Long.class);

    private final StringRedisTemplate redis;
    private final String prefix;
    private final String channel;

    public RedisLock(StringRedisTemplate redis, RedisMessageListenerContainer listeners, String prefix) {
        this.redis = redis;
        this.prefix = prefix + ":";
        this.channel = prefix + ":released";
        listeners.addMessageListener((message, pattern) -> {
            String fullKey = new String(message.getBody(), StandardCharsets.UTF_8);
            if (fullKey.startsWith(this.prefix)) released(fullKey.substring(this.prefix.length()));
        }, new ChannelTopic(channel));
    }

    @Override
    protected boolean acquire(String key, String token, Duration lease) {
        return Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(prefix + key, token, lease));
    }

    @Override
    protected void release(String key, String token) {
        redis.execute(RELEASE, List.of(prefix + key), token, channel);
    }

    @Override
    protected long remainingLeaseMillis(String key) {
        Long ttl = redis.getExpire(prefix + key, TimeUnit.MILLISECONDS);
        return ttl == null || ttl < 0 ? 0 : ttl;
    }
}
