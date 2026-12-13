package com.chaitalk.notify;

import com.chaitalk.block.BlockService;
import com.chaitalk.chat.Conversation;
import com.chaitalk.chat.ConversationType;
import com.chaitalk.chat.ChatRepos.MessageRepository;
import com.chaitalk.chat.Message;
import com.chaitalk.common.AppException;
import com.chaitalk.common.ErrorCode;
import com.chaitalk.notify.NotifyRepos.NotificationRepository;
import com.chaitalk.notify.NotifyRepos.SettingsRepository;
import com.chaitalk.realtime.RealtimeNotifier;
import com.chaitalk.user.User;
import com.chaitalk.user.UserRepository;
import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

@Service
public class NotificationService {
    public record NotificationDto(String id, Notification.Type type, String conversationId, String messageId,
                                  String actorId, String actorName, String snippet, boolean read, Instant createdAt) {
        static NotificationDto of(Notification n) {
            return new NotificationDto(n.id, n.type, n.conversationId, n.messageId, n.actorId, n.actorName, n.snippet, n.read, n.createdAt);
        }
    }

    public record SettingsDto(boolean notifyMentions, boolean notifyReplies, boolean notifyDirectMessages,
                              boolean desktop, String theme, Set<String> mutedConversationIds) {
        static SettingsDto of(UserSettings s) {
            return new SettingsDto(s.notifyMentions, s.notifyReplies, s.notifyDirectMessages, s.desktop, s.theme, Set.copyOf(s.mutedConversationIds));
        }
    }

    private final NotificationRepository notifications;
    private final SettingsRepository settings;
    private final UserRepository users;
    private final BlockService blocks;
    private final RealtimeNotifier notifier;
    private final MessageRepository messages;

    public NotificationService(NotificationRepository notifications, SettingsRepository settings, UserRepository users,
                               BlockService blocks, RealtimeNotifier notifier, MessageRepository messages) {
        this.notifications = notifications;
        this.settings = settings;
        this.users = users;
        this.blocks = blocks;
        this.notifier = notifier;
        this.messages = messages;
    }

    // ---------- producing notifications ----------

    /** Called after a message is stored. DMs are skipped: the unread badge already covers them. */
    public void onMessage(Conversation conv, Message m, List<String> memberIds) {
        if (conv.type == ConversationType.DIRECT || m.deleted) return;
        Map<String, User> members = users.findAllById(memberIds).stream().collect(Collectors.toMap(u -> u.id, Function.identity()));
        User sender = members.get(m.senderId);
        if (sender == null) return;

        Map<String, Notification.Type> targets = new LinkedHashMap<>();
        for (User u : mentioned(m.content, members.values(), m.senderId)) targets.put(u.id, Notification.Type.MENTION);
        if (m.replyToId != null) {
            // the author of the message being replied to (mention wins if both apply)
            messageAuthor(m.replyToId, members).ifPresent(id -> targets.putIfAbsent(id, Notification.Type.REPLY));
        }
        targets.remove(m.senderId);

        String snippet = m.content == null || m.content.isBlank()
                ? (m.attachments.isEmpty() ? "" : "📎 " + m.attachments.get(0).name)
                : (m.content.length() > 100 ? m.content.substring(0, 100) : m.content);
        targets.forEach((userId, type) -> {
            UserSettings s = settingsFor(userId);
            if (s.mutedConversationIds.contains(conv.id)) return;
            if (type == Notification.Type.MENTION && !s.notifyMentions) return;
            if (type == Notification.Type.REPLY && !s.notifyReplies) return;
            if (blocks.hasBlocked(userId, m.senderId)) return; // you never get pinged by someone you blocked
            deliver(userId, type, conv.id, m.id, sender.id, sender.name, snippet);
        });
    }

    public void onInvite(String inviteeId, String inviterId, String inviterName, String workspaceName) {
        if (blocks.hasBlocked(inviteeId, inviterId)) return;
        deliver(inviteeId, Notification.Type.INVITE, null, null, inviterId, inviterName, inviterName + " invited you to " + workspaceName);
    }

    /** "@Name" with a word boundary after it, case-insensitive. Names may contain spaces ("@Asha Rao"). */
    static List<User> mentioned(String content, Collection<User> candidates, String senderId) {
        if (content == null || !content.contains("@")) return List.of();
        List<User> out = new ArrayList<>();
        for (User u : candidates) {
            if (u.id.equals(senderId) || u.name == null || u.name.isBlank()) continue;
            if (Pattern.compile("(?i)(?<![\\w@])@" + Pattern.quote(u.name.trim()) + "(?!\\w)").matcher(content).find()) out.add(u);
        }
        return out;
    }

    private Optional<String> messageAuthor(String messageId, Map<String, User> members) {
        return messages.findById(messageId).map(x -> x.senderId).filter(members::containsKey);
    }

    private void deliver(String userId, Notification.Type type, String conversationId, String messageId,
                         String actorId, String actorName, String snippet) {
        Notification n = new Notification();
        n.userId = userId;
        n.type = type;
        n.conversationId = conversationId;
        n.messageId = messageId;
        n.actorId = actorId;
        n.actorName = actorName;
        n.snippet = snippet;
        n = notifications.save(n);
        notifier.toUsers(List.of(userId), "NOTIFICATION_NEW", NotificationDto.of(n));
    }

    // ---------- reading / managing ----------

    public List<NotificationDto> latest(String me) {
        return notifications.findByUserIdOrderByCreatedAtDesc(me, PageRequest.of(0, 50)).stream().map(NotificationDto::of).toList();
    }

    public long unreadCount(String me) {
        return notifications.countByUserIdAndReadFalse(me);
    }

    public void markRead(String me, String id) {
        Notification n = notifications.findById(id).filter(x -> x.userId.equals(me))
                .orElseThrow(() -> new AppException(ErrorCode.NOT_FOUND, "Notification not found"));
        if (!n.read) {
            n.read = true;
            notifications.save(n);
            notifier.toUsers(List.of(me), "NOTIFICATIONS_CHANGED", Map.of());
        }
    }

    public void markAllRead(String me) {
        List<Notification> unread = notifications.findByUserIdAndReadFalse(me);
        unread.forEach(n -> n.read = true);
        notifications.saveAll(unread);
        notifier.toUsers(List.of(me), "NOTIFICATIONS_CHANGED", Map.of());
    }

    public SettingsDto getSettings(String me) {
        return SettingsDto.of(settingsFor(me));
    }

    public SettingsDto updateSettings(String me, boolean mentions, boolean replies, boolean dms, boolean desktop, String theme) {
        if (!Set.of("light", "dark", "system").contains(theme)) throw new AppException(ErrorCode.VALIDATION_FAILED, "Unknown theme");
        UserSettings s = settingsFor(me);
        s.id = me;
        s.notifyMentions = mentions;
        s.notifyReplies = replies;
        s.notifyDirectMessages = dms;
        s.desktop = desktop;
        s.theme = theme;
        return SettingsDto.of(settings.save(s));
    }

    public Set<String> setMuted(String me, String conversationId, boolean muted) {
        UserSettings s = settingsFor(me);
        s.id = me;
        if (muted) s.mutedConversationIds.add(conversationId);
        else s.mutedConversationIds.remove(conversationId);
        settings.save(s);
        notifier.toUsers(List.of(me), "SETTINGS_CHANGED", Map.of());
        return s.mutedConversationIds;
    }

    public Set<String> mutedConversations(String me) {
        return settingsFor(me).mutedConversationIds;
    }

    private UserSettings settingsFor(String userId) {
        return settings.findById(userId).orElseGet(() -> {
            UserSettings s = new UserSettings();
            s.id = userId;
            return s;
        });
    }
}
