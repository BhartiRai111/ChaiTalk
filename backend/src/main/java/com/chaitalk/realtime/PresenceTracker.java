package com.chaitalk.realtime;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import org.springframework.context.event.EventListener;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionConnectedEvent;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

/**
 * A user is online while at least one of their sockets (tabs/devices) is connected. Counting sockets is what
 * makes multi-tab work: closing one tab must not flip you offline. Per-instance for now (Redis in v3).
 */
@Component
public class PresenceTracker {
    private final Map<String, Integer> socketsPerUser = new ConcurrentHashMap<>();
    private final Map<String, String> userBySession = new ConcurrentHashMap<>();
    private final RealtimeNotifier notifier;

    public PresenceTracker(RealtimeNotifier notifier) {
        this.notifier = notifier;
    }

    @EventListener
    public void connected(SessionConnectedEvent e) {
        var acc = StompHeaderAccessor.wrap(e.getMessage());
        if (acc.getUser() == null || acc.getSessionId() == null) return;
        String userId = acc.getUser().getName();
        if (userBySession.putIfAbsent(acc.getSessionId(), userId) != null) return;
        int n = socketsPerUser.merge(userId, 1, Integer::sum);
        if (n == 1) notifier.broadcast("/topic/presence", Map.of("userId", userId, "online", true));
    }

    @EventListener
    public void disconnected(SessionDisconnectEvent e) {
        String userId = userBySession.remove(e.getSessionId());
        if (userId == null) return;
        Integer left = socketsPerUser.compute(userId, (k, v) -> v == null || v <= 1 ? null : v - 1);
        if (left == null) notifier.broadcast("/topic/presence", Map.of("userId", userId, "online", false));
    }

    public boolean isOnline(String userId) {
        return socketsPerUser.containsKey(userId);
    }

    public Set<String> onlineAmong(Set<String> userIds) {
        return userIds.stream().filter(this::isOnline).collect(Collectors.toSet());
    }
}
