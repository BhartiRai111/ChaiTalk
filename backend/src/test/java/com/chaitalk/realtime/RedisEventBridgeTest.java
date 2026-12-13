package com.chaitalk.realtime;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.connection.DefaultMessage;
import org.springframework.data.redis.core.StringRedisTemplate;

/** Publishes on "server 1", feeds the same bytes to "server 2": the event must arrive intact. */
class RedisEventBridgeTest {
    ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule())
            .disable(com.fasterxml.jackson.databind.SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    @Test
    void userEventSurvivesTheRoundTripAndReachesLocalSockets() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        LocalDelivery server2 = mock(LocalDelivery.class);
        RedisEventBridge server1Bridge = new RedisEventBridge(redis, mapper, mock(LocalDelivery.class));
        RedisEventBridge server2Bridge = new RedisEventBridge(redis, mapper, server2);

        server1Bridge.publishToUsers(List.of("alice", "bob"), "MESSAGE_NEW", Map.of("content", "hi", "at", Instant.parse("2026-01-01T00:00:00Z")));
        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        verify(redis).convertAndSend(eq(RedisEventBridge.CHANNEL), json.capture());

        server2Bridge.onMessage(new DefaultMessage(RedisEventBridge.CHANNEL.getBytes(), json.getValue().getBytes()), null);
        ArgumentCaptor<Object> data = ArgumentCaptor.forClass(Object.class);
        verify(server2).toUsers(eq(List.of("alice", "bob")), eq("MESSAGE_NEW"), data.capture());
        org.assertj.core.api.Assertions.assertThat(data.getValue().toString()).contains("\"content\":\"hi\"").contains("2026-01-01T00:00:00Z");
    }

    @Test
    void broadcastGoesToTheTopic() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        LocalDelivery local = mock(LocalDelivery.class);
        RedisEventBridge b = new RedisEventBridge(redis, mapper, local);
        b.publishBroadcast("/topic/presence", Map.of("userId", "u1", "online", true));
        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        verify(redis).convertAndSend(eq(RedisEventBridge.CHANNEL), json.capture());
        b.onMessage(new DefaultMessage(RedisEventBridge.CHANNEL.getBytes(), json.getValue().getBytes()), null);
        verify(local).broadcast(eq("/topic/presence"), any());
    }

    @Test
    void garbageOnTheChannelIsDroppedNotFatal() {
        LocalDelivery local = mock(LocalDelivery.class);
        new RedisEventBridge(mock(StringRedisTemplate.class), mapper, local)
                .onMessage(new DefaultMessage("c".getBytes(), "not json".getBytes()), null);
        verifyNoInteractions(local);
    }
}
