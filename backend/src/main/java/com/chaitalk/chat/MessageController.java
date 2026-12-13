package com.chaitalk.chat;

import com.chaitalk.auth.AuthUser;
import com.chaitalk.chat.ChatDtos.EditRequest;
import com.chaitalk.chat.ChatDtos.MessageDto;
import com.chaitalk.chat.ChatDtos.SearchHit;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class MessageController {
    private final MessageService svc;

    public MessageController(MessageService svc) {
        this.svc = svc;
    }

    @PatchMapping("/messages/{id}")
    public MessageDto edit(@AuthenticationPrincipal AuthUser me, @PathVariable String id, @Valid @RequestBody EditRequest req) {
        return svc.edit(me.userId(), id, req.content());
    }

    @DeleteMapping("/messages/{id}")
    public MessageDto delete(@AuthenticationPrincipal AuthUser me, @PathVariable String id) {
        return svc.delete(me.userId(), id);
    }

    @PutMapping("/messages/{id}/reactions/{emoji}")
    public MessageDto react(@AuthenticationPrincipal AuthUser me, @PathVariable String id, @PathVariable String emoji) {
        return svc.react(me.userId(), id, emoji, true);
    }

    @DeleteMapping("/messages/{id}/reactions/{emoji}")
    public MessageDto unreact(@AuthenticationPrincipal AuthUser me, @PathVariable String id, @PathVariable String emoji) {
        return svc.react(me.userId(), id, emoji, false);
    }

    @PutMapping("/messages/{id}/pin")
    public MessageDto pin(@AuthenticationPrincipal AuthUser me, @PathVariable String id) {
        return svc.pin(me.userId(), id, true);
    }

    @DeleteMapping("/messages/{id}/pin")
    public MessageDto unpin(@AuthenticationPrincipal AuthUser me, @PathVariable String id) {
        return svc.pin(me.userId(), id, false);
    }

    @GetMapping("/conversations/{id}/pins")
    public List<MessageDto> pins(@AuthenticationPrincipal AuthUser me, @PathVariable String id) {
        return svc.pins(me.userId(), id);
    }

    @GetMapping("/search")
    public List<SearchHit> search(@AuthenticationPrincipal AuthUser me, @RequestParam String q) {
        return svc.search(me.userId(), q);
    }
}
