package com.chaitalk.user;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

@Document("users")
public class User {
    @Id public String id;
    @Indexed(unique = true) public String email;
    public String name;
    public String passwordHash;
    public boolean emailVerified;
    public String avatarFileId;
    public Instant createdAt = Instant.now();
}
