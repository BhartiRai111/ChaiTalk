package com.chaitalk.workspace;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

@Document("workspaces")
public class Workspace {
    @Id public String id;
    public String name;
    public String ownerId;
    public Instant createdAt = Instant.now();
}
