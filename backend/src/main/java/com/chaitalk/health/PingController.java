package com.chaitalk.health;

import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Cheap liveness check for the frontend. Full Mongo/Redis health is at /actuator/health. */
@RestController
public class PingController {
    private final String instanceId;

    public PingController(@org.springframework.beans.factory.annotation.Value("${app.realtime.instance-id:local}") String instanceId) {
        this.instanceId = instanceId;
    }

    @GetMapping("/api/ping")
    public Map<String, String> ping() {
        return Map.of("status", "ok", "app", "ChaiTalk", "instance", instanceId);
    }
}
