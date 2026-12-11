package com.chaitalk.auth;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

@Document("otps")
public class Otp {
    public enum Purpose { VERIFY_EMAIL, RESET_PASSWORD }

    @Id public String id;
    @Indexed public String email;
    public Purpose purpose;
    public String codeHash;
    public int attempts;
    public Instant createdAt = Instant.now();
    /** Mongo TTL index deletes the document once this time passes. */
    @Indexed(expireAfterSeconds = 0) public Instant expiresAt;
}
