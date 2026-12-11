package com.chaitalk.realtime;

import java.util.Collection;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

/**
 * The single exit point for pushing events to users. In v3 this is where Redis pub/sub plugs in so a user
 * connected to server 2 receives events produced on server 1.
 */
@Component
public class RealtimeNotifier {
    public record Event(String type, Object data) {}

    private final SimpMessagingTemplate template;

    public RealtimeNotifier(SimpMessagingTemplate template) {
        this.template = template;
    }

    public void toUsers(Collection<String> userIds, String type, Object data) {
        Event e = new Event(type, data);
        for (String id : userIds) template.convertAndSendToUser(id, "/queue/events", e);
    }

    public void broadcast(String destination, Object payload) {
        template.convertAndSend(destination, payload);
    }
}
