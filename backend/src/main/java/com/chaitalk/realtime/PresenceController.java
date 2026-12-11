package com.chaitalk.realtime;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class PresenceController {
    private final PresenceTracker presence;

    public PresenceController(PresenceTracker presence) {
        this.presence = presence;
    }

    /** Snapshot used right after (re)connecting; live changes arrive on /topic/presence. */
    @GetMapping("/api/presence")
    public Set<String> online(@RequestParam String userIds) {
        return presence.onlineAmong(Arrays.stream(userIds.split(",")).filter(s -> !s.isBlank()).limit(500).collect(Collectors.toSet()));
    }
}
