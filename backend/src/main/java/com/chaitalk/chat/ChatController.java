package com.chaitalk.chat;

import com.chaitalk.auth.AuthUser;
import com.chaitalk.chat.ChatDtos.*;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class ChatController {
    private final ChatService chat;

    public ChatController(ChatService chat) {
        this.chat = chat;
    }

    @PostMapping("/dms")
    public ConversationDto dm(@AuthenticationPrincipal AuthUser me, @Valid @RequestBody DmRequest req) {
        var c = chat.getOrCreateDm(me.userId(), req.userId());
        return one(me, c.id);
    }

    @PostMapping("/groups")
    @ResponseStatus(HttpStatus.CREATED)
    public ConversationDto group(@AuthenticationPrincipal AuthUser me, @Valid @RequestBody GroupRequest req) {
        var c = chat.createGroup(me.userId(), req.name(), req.memberIds());
        return one(me, c.id);
    }

    @GetMapping("/conversations")
    public List<ConversationDto> list(@AuthenticationPrincipal AuthUser me) {
        return chat.myConversations(me.userId());
    }

    /** Cursor pagination: ?before=<id> for older pages, ?after=<id> to catch up after a reconnect. */
    @GetMapping("/conversations/{id}/messages")
    public MessagePage history(@AuthenticationPrincipal AuthUser me, @PathVariable String id,
                               @RequestParam(required = false) String before, @RequestParam(required = false) String after,
                               @RequestParam(defaultValue = "30") int limit) {
        return chat.history(me.userId(), id, before, after, limit);
    }

    @PostMapping("/conversations/{id}/messages")
    @ResponseStatus(HttpStatus.CREATED)
    public MessageDto send(@AuthenticationPrincipal AuthUser me, @PathVariable String id, @Valid @RequestBody RestSendRequest req) {
        return chat.send(me.userId(), id, req.content(), req.clientMessageId(), req.replyToId(), req.attachmentIds());
    }

    @PostMapping("/conversations/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void read(@AuthenticationPrincipal AuthUser me, @PathVariable String id, @Valid @RequestBody ReadRequest req) {
        chat.markRead(me.userId(), id, req.messageId());
    }

    @GetMapping("/conversations/{id}/members")
    public List<MemberDto> members(@AuthenticationPrincipal AuthUser me, @PathVariable String id) {
        return chat.membersOf(me.userId(), id);
    }

    @PostMapping("/channels/{id}/join")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void join(@AuthenticationPrincipal AuthUser me, @PathVariable String id) {
        chat.joinChannel(me.userId(), id);
    }

    @PostMapping("/channels/{id}/leave")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void leave(@AuthenticationPrincipal AuthUser me, @PathVariable String id) {
        chat.leaveChannel(me.userId(), id);
    }

    @PostMapping("/channels/{id}/members")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void addMember(@AuthenticationPrincipal AuthUser me, @PathVariable String id, @Valid @RequestBody AddMemberRequest req) {
        chat.addToChannel(me.userId(), id, req.userId());
    }

    private ConversationDto one(AuthUser me, String id) {
        return chat.myConversations(me.userId()).stream().filter(d -> d.id().equals(id)).findFirst().orElseThrow();
    }
}
