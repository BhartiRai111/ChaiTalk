package com.chaitalk.workspace;

import com.chaitalk.auth.AuthUser;
import com.chaitalk.chat.ChatDtos.ChannelRequest;
import com.chaitalk.chat.ChatDtos.ConversationDto;
import com.chaitalk.chat.ChatService;
import com.chaitalk.workspace.WorkspaceService.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class WorkspaceController {
    record CreateWorkspaceRequest(@NotBlank @Size(max = 60) String name) {}
    record InviteRequest(@NotBlank @Email String email, Role role) {}

    private final WorkspaceService workspaces;
    private final ChatService chat;

    public WorkspaceController(WorkspaceService workspaces, ChatService chat) {
        this.workspaces = workspaces;
        this.chat = chat;
    }

    @PostMapping("/workspaces")
    @ResponseStatus(HttpStatus.CREATED)
    public WorkspaceDto create(@AuthenticationPrincipal AuthUser me, @Valid @RequestBody CreateWorkspaceRequest req) {
        return workspaces.create(me.userId(), req.name());
    }

    @GetMapping("/workspaces")
    public List<WorkspaceDto> mine(@AuthenticationPrincipal AuthUser me) {
        return workspaces.mine(me.userId());
    }

    @GetMapping("/workspaces/{id}/members")
    public List<MemberDto> members(@AuthenticationPrincipal AuthUser me, @PathVariable String id) {
        return workspaces.membersOf(me.userId(), id);
    }

    @PostMapping("/workspaces/{id}/invites")
    @ResponseStatus(HttpStatus.CREATED)
    public InviteDto invite(@AuthenticationPrincipal AuthUser me, @PathVariable String id, @Valid @RequestBody InviteRequest req) {
        return workspaces.invite(me.userId(), id, req.email(), req.role() == null ? Role.MEMBER : req.role());
    }

    @GetMapping("/invites")
    public List<InviteDto> myInvites(@AuthenticationPrincipal AuthUser me) {
        return workspaces.myInvites(me.userId());
    }

    @PostMapping("/invites/{id}/accept")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void accept(@AuthenticationPrincipal AuthUser me, @PathVariable String id) {
        workspaces.accept(me.userId(), id);
    }

    @PostMapping("/invites/{id}/reject")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reject(@AuthenticationPrincipal AuthUser me, @PathVariable String id) {
        workspaces.reject(me.userId(), id);
    }

    @PostMapping("/workspaces/{id}/channels")
    @ResponseStatus(HttpStatus.CREATED)
    public ConversationDto createChannel(@AuthenticationPrincipal AuthUser me, @PathVariable String id,
                                         @Valid @RequestBody ChannelRequest req) {
        var c = chat.createChannel(me.userId(), id, req.name(), req.privateChannel());
        return chat.listChannels(me.userId(), id).stream().filter(d -> d.id().equals(c.id)).findFirst().orElseThrow();
    }

    @GetMapping("/workspaces/{id}/channels")
    public List<ConversationDto> channels(@AuthenticationPrincipal AuthUser me, @PathVariable String id) {
        return chat.listChannels(me.userId(), id);
    }
}
