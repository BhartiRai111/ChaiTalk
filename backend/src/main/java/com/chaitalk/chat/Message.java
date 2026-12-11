package com.chaitalk.chat;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * `id` (ObjectId) is the pagination cursor: unique and time-ordered even when two messages share a millisecond.
 * The unique clientMessageId index makes sends idempotent, so retries on flaky networks never duplicate.
 */
@Document("messages")
@CompoundIndex(name = "dedupe", def = "{'conversationId': 1, 'senderId': 1, 'clientMessageId': 1}", unique = true)
public class Message {
    @Id public String id;
    public String conversationId;
    public String senderId;
    public String clientMessageId;
    public String content;
    public Instant createdAt = Instant.now();
}
