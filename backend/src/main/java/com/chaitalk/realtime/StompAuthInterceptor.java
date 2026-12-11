package com.chaitalk.realtime;

import com.chaitalk.auth.JwtService;
import java.util.List;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.stereotype.Component;

/** Authenticates the STOMP CONNECT frame with the JWT and limits what a client may subscribe to. */
@Component
public class StompAuthInterceptor implements ChannelInterceptor {
    private final JwtService jwt;

    public StompAuthInterceptor(JwtService jwt) {
        this.jwt = jwt;
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor acc = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (acc == null || acc.getCommand() == null) return message;

        if (StompCommand.CONNECT.equals(acc.getCommand())) {
            String header = acc.getFirstNativeHeader("Authorization");
            if (header == null || !header.startsWith("Bearer ")) throw new MessagingException("Missing token");
            var user = jwt.parse(header.substring(7)).orElseThrow(() -> new MessagingException("Invalid or expired token"));
            acc.setUser(new UsernamePasswordAuthenticationToken(user, null, List.of()));
        } else if (StompCommand.SUBSCRIBE.equals(acc.getCommand())) {
            String dest = acc.getDestination();
            // Everything personal arrives on /user/queue/*; presence is the only shared topic.
            boolean ok = dest != null && (dest.startsWith("/user/queue/") || dest.equals("/topic/presence"));
            if (!ok) throw new MessagingException("Subscription not allowed: " + dest);
        }
        return message;
    }
}
