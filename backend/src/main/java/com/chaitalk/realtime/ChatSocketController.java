package com.chaitalk.realtime;

import com.chaitalk.auth.AuthUser;
import com.chaitalk.chat.ChatDtos.SendMessageRequest;
import com.chaitalk.chat.ChatService;
import com.chaitalk.common.ApiError;
import com.chaitalk.common.AppException;
import com.chaitalk.common.ErrorCode;
import jakarta.validation.Valid;
import java.security.Principal;
import java.time.Instant;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.handler.annotation.MessageExceptionHandler;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.simp.annotation.SendToUser;
import org.springframework.stereotype.Controller;

/** Client -> server frames. Server -> client events go out through RealtimeNotifier. */
@Controller
public class ChatSocketController {
    private static final Logger log = LoggerFactory.getLogger(ChatSocketController.class);
    private final ChatService chat;

    public ChatSocketController(ChatService chat) {
        this.chat = chat;
    }

    @MessageMapping("/chat.send")
    public void send(Principal principal, @Valid SendMessageRequest req) {
        chat.send(userId(principal), req.conversationId(), req.content(), req.clientMessageId(), req.replyToId(), req.attachmentIds());
    }

    @MessageMapping("/chat.typing")
    public void typing(Principal principal, Map<String, Object> body) {
        chat.typing(userId(principal), String.valueOf(body.get("conversationId")), Boolean.TRUE.equals(body.get("typing")));
    }

    @MessageMapping("/chat.read")
    public void read(Principal principal, Map<String, String> body) {
        chat.markRead(userId(principal), body.get("conversationId"), body.get("messageId"));
    }

    @MessageMapping("/chat.delivered")
    public void delivered(Principal principal, Map<String, String> body) {
        chat.markDelivered(userId(principal), body.get("conversationId"), body.get("messageId"));
    }

    @MessageExceptionHandler(AppException.class)
    @SendToUser("/queue/errors")
    public ApiError appError(AppException e) {
        return new ApiError(e.code(), e.getMessage(), null, null, Instant.now());
    }

    @MessageExceptionHandler(Exception.class)
    @SendToUser("/queue/errors")
    public ApiError unexpected(Exception e) {
        log.warn("Socket frame failed", e);
        return new ApiError(ErrorCode.BAD_REQUEST, "Could not process message", null, null, Instant.now());
    }

    private static String userId(Principal p) {
        if (p instanceof org.springframework.security.authentication.UsernamePasswordAuthenticationToken t
                && t.getPrincipal() instanceof AuthUser u) return u.userId();
        return p.getName();
    }
}
