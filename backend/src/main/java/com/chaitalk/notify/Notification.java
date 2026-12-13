package com.chaitalk.notify;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

@Document("notifications")
@CompoundIndex(name = "user_newest", def = "{'userId': 1, 'createdAt': -1}")
public class Notification {
    public enum Type { MENTION, REPLY, INVITE }

    @Id public String id;
    public String userId;
    public Type type;
    public String conversationId;
    public String messageId;
    public String actorId;
    public String actorName;
    public String snippet;
    public boolean read;
    /** Notifications are self-cleaning: Mongo deletes them after 30 days. */
    @Indexed(expireAfterSeconds = 2_592_000) public Instant createdAt = Instant.now();
}
