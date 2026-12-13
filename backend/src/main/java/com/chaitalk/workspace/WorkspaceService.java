package com.chaitalk.workspace;

import com.chaitalk.chat.ChatService;
import com.chaitalk.common.AppException;
import com.chaitalk.common.ErrorCode;
import com.chaitalk.notify.NotificationService;
import com.chaitalk.realtime.RealtimeNotifier;
import com.chaitalk.user.User;
import com.chaitalk.user.UserDto;
import com.chaitalk.user.UserRepository;
import com.chaitalk.workspace.Repos.*;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

@Service
public class WorkspaceService {
    public record WorkspaceDto(String id, String name, Role role) {}
    public record MemberDto(UserDto user, Role role) {}
    public record InviteDto(String id, String workspaceId, String workspaceName, String email, Role role, String status) {}

    private final WorkspaceRepository workspaces;
    private final WorkspaceMemberRepository members;
    private final InviteRepository invites;
    private final UserRepository users;
    private final ChatService chat;
    private final RealtimeNotifier notifier;
    private final NotificationService notifications;

    public WorkspaceService(WorkspaceRepository workspaces, WorkspaceMemberRepository members, InviteRepository invites,
                            UserRepository users, ChatService chat, RealtimeNotifier notifier,
                            NotificationService notifications) {
        this.workspaces = workspaces;
        this.members = members;
        this.invites = invites;
        this.users = users;
        this.chat = chat;
        this.notifier = notifier;
        this.notifications = notifications;
    }

    public WorkspaceDto create(String me, String name) {
        Workspace w = new Workspace();
        w.name = name.trim();
        w.ownerId = me;
        w = workspaces.save(w);
        addMember(w.id, me, Role.OWNER);
        chat.createChannel(me, w.id, "general", false);
        return new WorkspaceDto(w.id, w.name, Role.OWNER);
    }

    public List<WorkspaceDto> mine(String me) {
        List<WorkspaceMember> mine = members.findByUserId(me);
        Map<String, Workspace> byId = workspaces.findAllById(mine.stream().map(m -> m.workspaceId).toList()).stream()
                .collect(Collectors.toMap(w -> w.id, Function.identity()));
        return mine.stream().filter(m -> byId.containsKey(m.workspaceId))
                .map(m -> new WorkspaceDto(m.workspaceId, byId.get(m.workspaceId).name, m.role)).toList();
    }

    public List<MemberDto> membersOf(String me, String workspaceId) {
        requireMember(workspaceId, me);
        List<WorkspaceMember> list = members.findByWorkspaceId(workspaceId);
        Map<String, User> byId = users.findAllById(list.stream().map(m -> m.userId).toList()).stream()
                .collect(Collectors.toMap(u -> u.id, Function.identity()));
        return list.stream().filter(m -> byId.containsKey(m.userId))
                .map(m -> new MemberDto(UserDto.of(byId.get(m.userId)), m.role)).toList();
    }

    public InviteDto invite(String me, String workspaceId, String rawEmail, Role role) {
        WorkspaceMember inviter = requireMember(workspaceId, me);
        if (!inviter.role.canInvite()) throw new AppException(ErrorCode.FORBIDDEN, "Only owners and admins can invite");
        if (role == Role.OWNER) throw new AppException(ErrorCode.BAD_REQUEST, "Cannot invite as owner");
        String email = rawEmail.trim().toLowerCase();
        var invitee = users.findByEmail(email);
        if (invitee.isPresent() && members.existsByWorkspaceIdAndUserId(workspaceId, invitee.get().id)) {
            throw new AppException(ErrorCode.CONFLICT, "Already a member");
        }
        if (invites.existsByWorkspaceIdAndEmailAndStatus(workspaceId, email, Invite.Status.PENDING)) {
            throw new AppException(ErrorCode.CONFLICT, "Invite already pending");
        }
        Invite i = new Invite();
        i.workspaceId = workspaceId;
        i.workspaceName = workspaces.findById(workspaceId).orElseThrow().name;
        i.email = email;
        i.role = role;
        i.invitedBy = me;
        i = invites.save(i);
        final Invite i2 = i;
        invitee.ifPresent(u -> notifications.onInvite(u.id, me, users.findById(me).map(x -> x.name).orElse("Someone"), i2.workspaceName));
        invitee.ifPresent(u -> notifier.toUsers(List.of(u.id), "INVITE_NEW", Map.of("inviteId", invites.findByEmailAndStatus(email, Invite.Status.PENDING).size())));
        return toDto(i);
    }

    public List<InviteDto> myInvites(String me) {
        return invites.findByEmailAndStatus(emailOf(me), Invite.Status.PENDING).stream().map(WorkspaceService::toDto).toList();
    }

    public void accept(String me, String inviteId) {
        Invite i = ownPending(me, inviteId);
        addMember(i.workspaceId, me, i.role);
        chat.joinGeneral(i.workspaceId, me);
        i.status = Invite.Status.ACCEPTED;
        invites.save(i);
    }

    public void reject(String me, String inviteId) {
        Invite i = ownPending(me, inviteId);
        i.status = Invite.Status.REJECTED;
        invites.save(i);
    }

    // ---------- helpers ----------

    private Invite ownPending(String me, String inviteId) {
        Invite i = invites.findById(inviteId).filter(x -> x.status == Invite.Status.PENDING && x.email.equals(emailOf(me)))
                .orElseThrow(() -> new AppException(ErrorCode.NOT_FOUND, "Invite not found"));
        return i;
    }

    private String emailOf(String userId) {
        return users.findById(userId).orElseThrow(() -> new AppException(ErrorCode.UNAUTHORIZED, "User not found")).email;
    }

    private WorkspaceMember requireMember(String workspaceId, String userId) {
        return members.findByWorkspaceIdAndUserId(workspaceId, userId)
                .orElseThrow(() -> new AppException(ErrorCode.NOT_FOUND, "Workspace not found"));
    }

    private void addMember(String workspaceId, String userId, Role role) {
        WorkspaceMember m = new WorkspaceMember();
        m.workspaceId = workspaceId;
        m.userId = userId;
        m.role = role;
        try {
            members.save(m);
        } catch (DuplicateKeyException ignored) {
            // already a member
        }
    }

    private static InviteDto toDto(Invite i) {
        return new InviteDto(i.id, i.workspaceId, i.workspaceName, i.email, i.role, i.status.name());
    }
}
