package com.chaitalk.chat;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/** Per-user state of a conversation: read pointer + unread counter (incremented on send, never COUNT()ed per request). */
@Document("conversation_members")
@CompoundIndex(name = "conv_user", def = "{'conversationId': 1, 'userId': 1}", unique = true)
public class ConversationMember {
    @Id public String id;
    public String conversationId;
    @Indexed public String userId;
    public String lastReadMessageId;
    /** Only maintained for DIRECT conversations. */
    public String lastDeliveredMessageId;
    public int unreadCount;
    public Instant joinedAt = Instant.now();
}
