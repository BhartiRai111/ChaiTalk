package com.chaitalk.config;

import com.chaitalk.realtime.RedisEventBridge;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

@Configuration
@ConditionalOnProperty(name = "app.realtime.mode", havingValue = "redis")
public class RedisConfig {
    @Bean
    RedisMessageListenerContainer redisListeners(RedisConnectionFactory cf, RedisEventBridge bridge) {
        RedisMessageListenerContainer c = new RedisMessageListenerContainer();
        c.setConnectionFactory(cf);
        c.addMessageListener(bridge, new ChannelTopic(RedisEventBridge.CHANNEL));
        return c;
    }
}
