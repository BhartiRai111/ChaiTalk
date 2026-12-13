package com.chaitalk.chat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.TextIndexed;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * `id` = "<conversationId>:<zero-padded per-conversation sequence>": the pagination cursor. The sequence comes from an
 * atomic $inc on the conversation, so order is exact no matter which backend instance handled the send
 * (ObjectIds are NOT ordered across instances: two servers in the same second sort by their random machine part).
 * The unique clientMessageId index makes sends idempotent, so retries on flaky networks never duplicate.
 * Text index uses language "none": no stemming/stop-words, which suits Hinglish better than English rules.
 */
@Document(collection = "messages", language = "none")
@CompoundIndex(name = "dedupe", def = "{'conversationId': 1, 'senderId': 1, 'clientMessageId': 1}", unique = true)
@CompoundIndex(name = "by_conversation", def = "{'conversationId': 1, '_id': -1}")
@CompoundIndex(name = "pins", def = "{'conversationId': 1, 'pinned': 1}")
public class Message {
    public static class Attachment {
        public String id;
        public String name;
        public String contentType;
        public long size;
    }

    @Id public String id;
    public String conversationId;
    public String senderId;
    public String clientMessageId;
    @TextIndexed public String content;
    public Instant createdAt = Instant.now();

    // ---- v2 ----
    public String replyToId;
    public Instant editedAt;
    /** Soft delete: the row stays (so reply previews and cursors keep working) but content/files are wiped. */
    public boolean deleted;
    public boolean pinned;
    public String pinnedBy;
    public Instant pinnedAt;
    /** emoji -> user ids. Updated with atomic $addToSet/$pull so two people reacting at once never lose a reaction. */
    public Map<String, Set<String>> reactions = new HashMap<>();
    public List<Attachment> attachments = new ArrayList<>();
}
