package com.chaitalk.config;

import java.time.Duration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/** Fixed window in Redis: INCR a per-minute key and let it expire. Two instances now share one budget per client. */
@Component
@ConditionalOnProperty(name = "app.realtime.mode", havingValue = "redis")
public class RedisRateLimiter implements RateLimiter {
    private final StringRedisTemplate redis;

    public RedisRateLimiter(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public boolean allow(String key, int perMinute) {
        String k = "rl:" + key + ":" + System.currentTimeMillis() / 60_000;
        Long n = redis.opsForValue().increment(k);
        if (n != null && n == 1) redis.expire(k, Duration.ofSeconds(70));
        return n == null || n <= perMinute;
    }
}
