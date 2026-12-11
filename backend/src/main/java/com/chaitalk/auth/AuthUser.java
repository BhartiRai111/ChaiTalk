package com.chaitalk.auth;

import java.security.Principal;

/** The authenticated caller: set by JwtAuthFilter (REST) and the STOMP interceptor (WebSocket). */
public record AuthUser(String userId, String sessionId) implements Principal {
    @Override
    public String getName() {
        return userId;
    }
}
