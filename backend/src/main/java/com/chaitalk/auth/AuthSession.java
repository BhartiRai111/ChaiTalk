package com.chaitalk.auth;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/** One login on one device. The refresh token is "<sessionId>.<secret>"; only hashes of the secret are stored. */
@Document("auth_sessions")
public class AuthSession {
    @Id public String id;
    @Indexed public String userId;
    public String tokenHash;
    /** Hash of the previous refresh secret: presenting it again means the token was stolen/reused. */
    public String prevTokenHash;
    public String device;
    public String ip;
    public Instant createdAt = Instant.now();
    public Instant lastUsedAt = Instant.now();
    @Indexed(expireAfterSeconds = 0) public Instant expiresAt;
    public boolean revoked;
}
