package com.chaitalk.block;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

@Document("blocks")
@CompoundIndex(name = "pair", def = "{'blockerId': 1, 'blockedId': 1}", unique = true)
public class Block {
    @Id public String id;
    @Indexed public String blockerId;
    public String blockedId;
    public Instant createdAt = Instant.now();
}
