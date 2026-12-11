package com.chaitalk.workspace;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

@Document("invites")
public class Invite {
    public enum Status { PENDING, ACCEPTED, REJECTED }

    @Id public String id;
    public String workspaceId;
    public String workspaceName;
    @Indexed public String email;
    public Role role;
    public Status status = Status.PENDING;
    public String invitedBy;
    public Instant createdAt = Instant.now();
}
