package com.chaitalk.notify;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

import com.chaitalk.block.BlockService;
import com.chaitalk.chat.ChatRepos.MessageRepository;
import com.chaitalk.chat.Conversation;
import com.chaitalk.chat.ConversationType;
import com.chaitalk.chat.Message;
import com.chaitalk.common.AppException;
import com.chaitalk.notify.NotifyRepos.NotificationRepository;
import com.chaitalk.notify.NotifyRepos.SettingsRepository;
import com.chaitalk.realtime.RealtimeNotifier;
import com.chaitalk.user.User;
import com.chaitalk.user.UserRepository;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class NotificationServiceTest {
    NotificationRepository notifications = mock(NotificationRepository.class);
    SettingsRepository settings = mock(SettingsRepository.class);
    UserRepository users = mock(UserRepository.class);
    BlockService blocks = mock(BlockService.class);
    RealtimeNotifier notifier = mock(RealtimeNotifier.class);
    MessageRepository messages = mock(MessageRepository.class);
    NotificationService svc;
    Conversation channel = new Conversation();
    User alice = user("alice", "Alice"), asha = user("asha", "Asha Rao"), bob = user("bob", "Bob");

    static User user(String id, String name) {
        User u = new User();
        u.id = id;
        u.name = name;
        return u;
    }

    static Message msg(String sender, String text) {
        Message m = new Message();
        m.id = "c1:000000000001";
        m.senderId = sender;
        m.content = text;
        return m;
    }

    @BeforeEach
    void setUp() {
        svc = new NotificationService(notifications, settings, users, blocks, notifier, messages);
        channel.id = "c1";
        channel.type = ConversationType.CHANNEL;
        when(users.findAllById(any())).thenReturn(List.of(alice, asha, bob));
        when(settings.findById(anyString())).thenReturn(Optional.empty());
        when(settings.save(any(UserSettings.class))).thenAnswer(i -> i.getArgument(0));
        when(notifications.save(any(Notification.class))).thenAnswer(i -> {
            Notification n = i.getArgument(0);
            n.id = "n-" + n.userId;
            return n;
        });
    }

    private List<Notification> saved() {
        ArgumentCaptor<Notification> c = ArgumentCaptor.forClass(Notification.class);
        verify(notifications, atLeast(0)).save(c.capture());
        return c.getAllValues();
    }

    @Test
    void mentionMatchesWholeNamesCaseInsensitively() {
        assertThat(NotificationService.mentioned("hi @asha rao, see this", List.of(asha), "x")).hasSize(1);
        assertThat(NotificationService.mentioned("hi @Asha Raoul", List.of(asha), "x")).isEmpty(); // longer word: not a mention
        assertThat(NotificationService.mentioned("mail me@bob.com", List.of(bob), "x")).isEmpty();   // not an @-mention
        assertThat(NotificationService.mentioned("@Bob!", List.of(bob), "x")).hasSize(1);
        assertThat(NotificationService.mentioned("@Bob", List.of(bob), "bob")).isEmpty();            // never notify yourself
    }

    @Test
    void mentionCreatesNotificationAndPushesIt() {
        svc.onMessage(channel, msg("alice", "ping @Bob and @Asha Rao"), List.of("alice", "bob", "asha"));
        assertThat(saved()).extracting(n -> n.userId).containsExactlyInAnyOrder("bob", "asha");
        assertThat(saved()).allMatch(n -> n.type == Notification.Type.MENTION && n.actorName.equals("Alice"));
        verify(notifier, times(2)).toUsers(any(), org.mockito.ArgumentMatchers.eq("NOTIFICATION_NEW"), any());
    }

    @Test
    void directMessagesNeverCreateListNotifications() {
        channel.type = ConversationType.DIRECT;
        svc.onMessage(channel, msg("alice", "@Bob hi"), List.of("alice", "bob"));
        verifyNoInteractions(notifications);
    }

    @Test
    void replyNotifiesTheOriginalAuthorButMentionWins() {
        Message original = msg("bob", "original");
        original.id = "c1:000000000000";
        when(messages.findById("c1:000000000000")).thenReturn(Optional.of(original));
        Message reply = msg("alice", "thanks");
        reply.replyToId = original.id;
        svc.onMessage(channel, reply, List.of("alice", "bob"));
        assertThat(saved()).singleElement().satisfies(n -> assertThat(n.type).isEqualTo(Notification.Type.REPLY));

        clearInvocations(notifications);
        reply.content = "thanks @Bob";
        svc.onMessage(channel, reply, List.of("alice", "bob"));
        assertThat(saved()).singleElement().satisfies(n -> assertThat(n.type).isEqualTo(Notification.Type.MENTION));
    }

    @Test
    void respectsMuteSettingsAndBlocks() {
        UserSettings muted = new UserSettings();
        muted.mutedConversationIds.add("c1");
        when(settings.findById("bob")).thenReturn(Optional.of(muted));
        UserSettings off = new UserSettings();
        off.notifyMentions = false;
        when(settings.findById("asha")).thenReturn(Optional.of(off));
        when(blocks.hasBlocked("alice", "bob")).thenReturn(false);

        svc.onMessage(channel, msg("alice", "@Bob @Asha Rao"), List.of("alice", "bob", "asha"));
        assertThat(saved()).isEmpty(); // bob muted the channel, asha turned mentions off

        when(settings.findById("bob")).thenReturn(Optional.empty());
        when(blocks.hasBlocked("bob", "alice")).thenReturn(true); // bob blocked alice
        svc.onMessage(channel, msg("alice", "@Bob"), List.of("alice", "bob", "asha"));
        assertThat(saved()).isEmpty();
    }

    @Test
    void rejectsUnknownTheme() {
        assertThatThrownBy(() -> svc.updateSettings("alice", true, true, true, false, "neon")).isInstanceOf(AppException.class);
        assertThat(svc.updateSettings("alice", true, false, true, true, "dark").theme()).isEqualTo("dark");
    }
}
