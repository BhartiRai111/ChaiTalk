package com.chaitalk.realtime;

import java.util.Collection;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

/** Pushes to sockets connected to THIS instance. If the user is connected elsewhere, this is a harmless no-op. */
@Component
public class LocalDelivery {
    private final SimpMessagingTemplate template;

    public LocalDelivery(SimpMessagingTemplate template) {
        this.template = template;
    }

    public void toUsers(Collection<String> userIds, String type, Object data) {
        RealtimeNotifier.Event e = new RealtimeNotifier.Event(type, data);
        for (String id : userIds) template.convertAndSendToUser(id, "/queue/events", e);
    }

    public void broadcast(String destination, Object payload) {
        template.convertAndSend(destination, payload);
    }
}
