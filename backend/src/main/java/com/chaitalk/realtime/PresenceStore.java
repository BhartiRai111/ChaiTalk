package com.chaitalk.realtime;

import java.util.Map;
import java.util.Set;

/** Who is online. A user is online while at least one of their sockets (tabs/devices, on ANY instance) is connected. */
public interface PresenceStore {
    /** @return true if this connection made the user go from offline to online */
    boolean connect(String userId, String sessionId);

    /** @return true if this disconnect made the user go offline */
    boolean disconnect(String userId, String sessionId);

    Set<String> onlineAmong(Set<String> userIds);

    /** Keeps this instance's live sessions from expiring (no-op for the in-memory store). */
    default void refresh(Map<String, String> sessionToUser) {}
}
