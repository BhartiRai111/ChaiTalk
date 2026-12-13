package com.chaitalk.realtime;

import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * One sorted set per user: member = socket session id, score = the time it expires. Each instance re-stamps its own
 * live sessions every few seconds, so if an instance crashes its users drop offline after the TTL instead of staying
 * "online" forever.
 */
@Component
@ConditionalOnProperty(name = "app.realtime.mode", havingValue = "redis")
public class RedisPresenceStore implements PresenceStore {
    static final long TTL_MS = 45_000;
    private final StringRedisTemplate redis;

    public RedisPresenceStore(StringRedisTemplate redis) {
        this.redis = redis;
    }

    private static String key(String userId) {
        return "presence:" + userId;
    }

    private long alive(String userId) {
        Long n = redis.opsForZSet().count(key(userId), System.currentTimeMillis(), Double.POSITIVE_INFINITY);
        return n == null ? 0 : n;
    }

    @Override
    public boolean connect(String userId, String sessionId) {
        boolean wasOffline = alive(userId) == 0;
        stamp(userId, sessionId);
        return wasOffline;
    }

    @Override
    public boolean disconnect(String userId, String sessionId) {
        redis.opsForZSet().remove(key(userId), sessionId);
        return alive(userId) == 0;
    }

    @Override
    public Set<String> onlineAmong(Set<String> userIds) {
        return userIds.stream().filter(id -> alive(id) > 0).collect(Collectors.toSet());
    }

    @Override
    public void refresh(Map<String, String> sessionToUser) {
        sessionToUser.forEach((session, user) -> stamp(user, session));
    }

    private void stamp(String userId, String sessionId) {
        redis.opsForZSet().add(key(userId), sessionId, System.currentTimeMillis() + TTL_MS);
        redis.expire(key(userId), Duration.ofMillis(TTL_MS * 2));
    }
}
