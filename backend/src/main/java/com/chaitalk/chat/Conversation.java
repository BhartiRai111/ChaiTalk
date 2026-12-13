package com.chaitalk.chat;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/** DMs, groups and channels share one collection; only `type` differs. */
@Document("conversations")
public class Conversation {
    @Id public String id;
    public ConversationType type;
    @Indexed public String workspaceId;
    public String name;
    public boolean privateChannel;
    /** For DIRECT only: "<smallerUserId>:<largerUserId>", so a pair can never get two DMs. */
    @Indexed(unique = true, sparse = true) public String directKey;
    public String createdBy;
    public Instant createdAt = Instant.now();
    /** Last sequence number handed out. Message ids are "<conversationId>:<seq, 12 digits>", so they sort in send order. */
    public long seq;
    public String lastMessageId;
    public Instant lastMessageAt;
    public String lastMessagePreview;
}
