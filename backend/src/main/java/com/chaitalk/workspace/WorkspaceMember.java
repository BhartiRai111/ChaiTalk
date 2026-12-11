package com.chaitalk.workspace;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

@Document("workspace_members")
@CompoundIndex(name = "ws_user", def = "{'workspaceId': 1, 'userId': 1}", unique = true)
public class WorkspaceMember {
    @Id public String id;
    public String workspaceId;
    @Indexed public String userId;
    public Role role;
    public Instant joinedAt = Instant.now();
}
