package com.chaitalk.files;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

@Document("files")
public class StoredFile {
    @Id public String id;
    public String ownerId;
    public String name;
    public String contentType;
    public long size;
    public String storageKey;
    /** Set when the file is attached to a message: from then on, members of that conversation may read it. */
    public String conversationId;
    public boolean avatar;
    public Instant createdAt = Instant.now();
}
