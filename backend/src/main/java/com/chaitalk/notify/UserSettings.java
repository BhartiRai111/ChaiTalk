package com.chaitalk.notify;

import java.util.HashSet;
import java.util.Set;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/** One document per user (id = userId). Absent document = all defaults. */
@Document("user_settings")
public class UserSettings {
    @Id public String id;
    public boolean notifyMentions = true;
    public boolean notifyReplies = true;
    /** Browser pop-ups for new messages in conversations that are not open (the browser still asks for permission). */
    public boolean notifyDirectMessages = true;
    public boolean desktop = false;
    /** light | dark | system */
    public String theme = "system";
    public Set<String> mutedConversationIds = new HashSet<>();
}
