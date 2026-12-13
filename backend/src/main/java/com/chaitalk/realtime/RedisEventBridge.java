package com.chaitalk.realtime;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/** Redis pub/sub fan-out between backend instances. Fire-and-forget: a missed event is healed by the client's resync. */
@Component
@ConditionalOnProperty(name = "app.realtime.mode", havingValue = "redis")
public class RedisEventBridge implements MessageListener {
    public static final String CHANNEL = "chaitalk:events";
    private static final Logger log = LoggerFactory.getLogger(RedisEventBridge.class);

    record Envelope(String kind, List<String> userIds, String type, String destination, JsonNode data) {}

    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;
    private final LocalDelivery local;

    public RedisEventBridge(StringRedisTemplate redis, ObjectMapper mapper, LocalDelivery local) {
        this.redis = redis;
        this.mapper = mapper;
        this.local = local;
    }

    public void publishToUsers(List<String> userIds, String type, Object data) {
        publish(new Envelope("USERS", userIds, type, null, mapper.valueToTree(data)));
    }

    public void publishBroadcast(String destination, Object payload) {
        publish(new Envelope("BROADCAST", null, null, destination, mapper.valueToTree(payload)));
    }

    private void publish(Envelope e) {
        try {
            redis.convertAndSend(CHANNEL, mapper.writeValueAsString(e));
        } catch (Exception ex) {
            log.error("Could not publish realtime event: {}", ex.getMessage());
        }
    }

    @Override
    public void onMessage(Message message, byte[] pattern) {
        try {
            Envelope e = mapper.readValue(message.getBody(), Envelope.class);
            if ("USERS".equals(e.kind())) local.toUsers(e.userIds(), e.type(), e.data());
            else local.broadcast(e.destination(), e.data());
        } catch (Exception ex) {
            log.warn("Dropped malformed realtime event: {}", ex.getMessage());
        }
    }
}
