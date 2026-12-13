package com.chaitalk.notify;

import com.chaitalk.auth.AuthUser;
import com.chaitalk.chat.ChatRepos.MemberRepository;
import com.chaitalk.common.AppException;
import com.chaitalk.common.ErrorCode;
import com.chaitalk.notify.NotificationService.NotificationDto;
import com.chaitalk.notify.NotificationService.SettingsDto;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class NotificationController {
    record SettingsRequest(boolean notifyMentions, boolean notifyReplies, boolean notifyDirectMessages, boolean desktop,
                           @NotBlank String theme) {}

    private final NotificationService svc;
    private final MemberRepository members;

    public NotificationController(NotificationService svc, MemberRepository members) {
        this.svc = svc;
        this.members = members;
    }

    @GetMapping("/notifications")
    public List<NotificationDto> list(@AuthenticationPrincipal AuthUser me) {
        return svc.latest(me.userId());
    }

    @GetMapping("/notifications/unread-count")
    public Map<String, Long> unread(@AuthenticationPrincipal AuthUser me) {
        return Map.of("count", svc.unreadCount(me.userId()));
    }

    @PostMapping("/notifications/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void read(@AuthenticationPrincipal AuthUser me, @PathVariable String id) {
        svc.markRead(me.userId(), id);
    }

    @PostMapping("/notifications/read-all")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void readAll(@AuthenticationPrincipal AuthUser me) {
        svc.markAllRead(me.userId());
    }

    @GetMapping("/settings")
    public SettingsDto settings(@AuthenticationPrincipal AuthUser me) {
        return svc.getSettings(me.userId());
    }

    @PutMapping("/settings")
    public SettingsDto update(@AuthenticationPrincipal AuthUser me, @Valid @RequestBody SettingsRequest r) {
        return svc.updateSettings(me.userId(), r.notifyMentions(), r.notifyReplies(), r.notifyDirectMessages(), r.desktop(), r.theme());
    }

    @PutMapping("/conversations/{id}/mute")
    public SettingsDto mute(@AuthenticationPrincipal AuthUser me, @PathVariable String id) {
        return muted(me, id, true);
    }

    @DeleteMapping("/conversations/{id}/mute")
    public SettingsDto unmute(@AuthenticationPrincipal AuthUser me, @PathVariable String id) {
        return muted(me, id, false);
    }

    private SettingsDto muted(AuthUser me, String conversationId, boolean on) {
        if (!members.existsByConversationIdAndUserId(conversationId, me.userId())) {
            throw new AppException(ErrorCode.NOT_FOUND, "Conversation not found");
        }
        svc.setMuted(me.userId(), conversationId, on);
        return svc.getSettings(me.userId());
    }
}
