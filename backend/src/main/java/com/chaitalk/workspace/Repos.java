package com.chaitalk.workspace;

import java.util.List;
import java.util.Optional;
import org.springframework.data.mongodb.repository.MongoRepository;

public final class Repos {
    private Repos() {}

    public interface WorkspaceRepository extends MongoRepository<Workspace, String> {}

    public interface WorkspaceMemberRepository extends MongoRepository<WorkspaceMember, String> {
        Optional<WorkspaceMember> findByWorkspaceIdAndUserId(String workspaceId, String userId);

        boolean existsByWorkspaceIdAndUserId(String workspaceId, String userId);

        List<WorkspaceMember> findByUserId(String userId);

        List<WorkspaceMember> findByWorkspaceId(String workspaceId);
    }

    public interface InviteRepository extends MongoRepository<Invite, String> {
        List<Invite> findByEmailAndStatus(String email, Invite.Status status);

        boolean existsByWorkspaceIdAndEmailAndStatus(String workspaceId, String email, Invite.Status status);
    }
}
