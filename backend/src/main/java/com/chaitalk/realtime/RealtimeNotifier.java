package com.chaitalk.realtime;

import java.util.Collection;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * The single exit point for pushing events to users. In "local" mode it delivers straight to this JVM's sockets.
 * In "redis" mode it publishes to a Redis channel instead; EVERY instance (including this one) receives it and
 * delivers to its own sockets, so a user connected to server 2 gets events produced on server 1.
 */
@Component
public class RealtimeNotifier {
    public record Event(String type, Object data) {}

    private final LocalDelivery local;
    private final RedisEventBridge bridge; // null in local mode

    public RealtimeNotifier(LocalDelivery local, ObjectProvider<RedisEventBridge> bridge) {
        this.local = local;
        this.bridge = bridge.getIfAvailable();
    }

    public void toUsers(Collection<String> userIds, String type, Object data) {
        if (userIds.isEmpty()) return;
        if (bridge != null) bridge.publishToUsers(List.copyOf(userIds), type, data);
        else local.toUsers(userIds, type, data);
    }

    public void broadcast(String destination, Object payload) {
        if (bridge != null) bridge.publishBroadcast(destination, payload);
        else local.broadcast(destination, payload);
    }
}
