package com.chaitalk.realtime;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "app.realtime.mode", havingValue = "local", matchIfMissing = true)
public class LocalPresenceStore implements PresenceStore {
    private final Map<String, Set<String>> sessionsByUser = new ConcurrentHashMap<>();

    @Override
    public boolean connect(String userId, String sessionId) {
        boolean[] first = {false};
        sessionsByUser.compute(userId, (k, v) -> {
            Set<String> set = v == null ? ConcurrentHashMap.newKeySet() : v;
            first[0] = set.isEmpty();
            set.add(sessionId);
            return set;
        });
        return first[0];
    }

    @Override
    public boolean disconnect(String userId, String sessionId) {
        boolean[] gone = {false};
        sessionsByUser.computeIfPresent(userId, (k, v) -> {
            v.remove(sessionId);
            gone[0] = v.isEmpty();
            return v.isEmpty() ? null : v;
        });
        return gone[0];
    }

    @Override
    public Set<String> onlineAmong(Set<String> userIds) {
        return userIds.stream().filter(sessionsByUser::containsKey).collect(Collectors.toSet());
    }
}
