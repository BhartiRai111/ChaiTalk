package com.chaitalk.realtime;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.context.event.EventListener;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionConnectedEvent;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

/** Listens to socket connect/disconnect on THIS instance and records them in the (possibly shared) PresenceStore. */
@Component
public class PresenceTracker {
    private final Map<String, String> userBySession = new ConcurrentHashMap<>();
    private final PresenceStore store;
    private final RealtimeNotifier notifier;

    public PresenceTracker(PresenceStore store, RealtimeNotifier notifier) {
        this.store = store;
        this.notifier = notifier;
    }

    @EventListener
    public void connected(SessionConnectedEvent e) {
        var acc = StompHeaderAccessor.wrap(e.getMessage());
        if (acc.getUser() == null || acc.getSessionId() == null) return;
        String userId = acc.getUser().getName();
        if (userBySession.putIfAbsent(acc.getSessionId(), userId) != null) return;
        if (store.connect(userId, acc.getSessionId())) {
            notifier.broadcast("/topic/presence", Map.of("userId", userId, "online", true));
        }
    }

    @EventListener
    public void disconnected(SessionDisconnectEvent e) {
        String userId = userBySession.remove(e.getSessionId());
        if (userId == null) return;
        if (store.disconnect(userId, e.getSessionId())) {
            notifier.broadcast("/topic/presence", Map.of("userId", userId, "online", false));
        }
    }

    @Scheduled(fixedDelay = 15_000)
    void heartbeat() {
        if (!userBySession.isEmpty()) store.refresh(Map.copyOf(userBySession));
    }

    public Set<String> onlineAmong(Set<String> userIds) {
        return store.onlineAmong(userIds);
    }
}
