package com.chaitalk.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

import com.chaitalk.chat.ChatDtos.MessageDto;
import com.chaitalk.chat.ChatRepos.*;
import com.chaitalk.common.AppException;
import com.chaitalk.common.ErrorCode;
import com.chaitalk.realtime.RealtimeNotifier;
import com.chaitalk.user.UserRepository;
import com.chaitalk.workspace.Repos.WorkspaceMemberRepository;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;

class ChatServiceTest {
    ConversationRepository conversations = mock(ConversationRepository.class);
    MemberRepository members = mock(MemberRepository.class);
    MessageRepository messages = mock(MessageRepository.class);
    MongoTemplate mongo = mock(MongoTemplate.class);
    RealtimeNotifier notifier = mock(RealtimeNotifier.class);
    ChatService chat;
    com.chaitalk.block.BlockService blocks = mock(com.chaitalk.block.BlockService.class);

    @BeforeEach
    void setUp() {
        chat = new ChatService(conversations, members, messages, mock(UserRepository.class),
                mock(WorkspaceMemberRepository.class), mongo, notifier, new MessageMapper(messages), mock(com.chaitalk.files.FileService.class),
                blocks, mock(com.chaitalk.notify.NotificationService.class));
        Conversation c = new Conversation();
        c.id = "c1";
        c.type = ConversationType.GROUP;
        when(conversations.findById("c1")).thenReturn(Optional.of(c));
        when(members.existsByConversationIdAndUserId("c1", "alice")).thenReturn(true);
        when(members.findByConversationId("c1")).thenReturn(List.of(member("alice"), member("bob")));
        Conversation seq = new Conversation();
        seq.seq = 7;
        when(mongo.findAndModify(any(), any(), any(), eq(Conversation.class))).thenReturn(seq);
    }

    @Test
    void nonMemberGetsNotFoundNotForbidden() {
        assertThatThrownBy(() -> chat.send("mallory", "c1", "hi", "k1", null, null))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.NOT_FOUND));
        verify(mongo, never()).insert(any(Message.class));
    }

    @Test
    void sendSavesBroadcastsToEveryMemberAndBumpsUnreadCounters() {
        MessageDto dto = chat.send("alice", "c1", "  hello  ", "k1", null, null);
        assertThat(dto.content()).isEqualTo("hello");
        assertThat(dto.id()).isEqualTo("c1:000000000007"); // conversation id + atomic sequence = exact send order
        verify(notifier).toUsers(List.of("alice", "bob"), "MESSAGE_NEW", dto);
        // conversation preview, others' unread $inc, sender's read pointer
        verify(mongo, times(2)).updateFirst(any(), any(), any(Class.class));
        verify(mongo).updateMulti(any(), any(), any(Class.class));
    }

    @Test
    void retryWithSameClientMessageIdDoesNotDuplicateOrRebroadcast() {
        Message stored = new Message();
        stored.id = "c1:000000000001";
        stored.conversationId = "c1";
        stored.content = "hello";
        when(messages.findByConversationIdAndSenderIdAndClientMessageId("c1", "alice", "k1")).thenReturn(Optional.of(stored));
        MessageDto dto = chat.send("alice", "c1", "hello", "k1", null, null);
        assertThat(dto.id()).isEqualTo(stored.id);
        verify(mongo, never()).insert(any(Message.class));
        verifyNoInteractions(notifier);
    }

    @Test
    void concurrentDuplicateInsertFallsBackToStoredMessage() {
        Message stored = new Message();
        stored.id = "c1:000000000002";
        when(mongo.insert(any(Message.class))).thenThrow(new DuplicateKeyException("dup"));
        when(messages.findByConversationIdAndSenderIdAndClientMessageId("c1", "alice", "k2"))
                .thenReturn(Optional.empty(), Optional.of(stored));
        assertThat(chat.send("alice", "c1", "x", "k2", null, null).id()).isEqualTo(stored.id);
        verifyNoInteractions(notifier);
    }

    @Test
    void blockedPairCannotMessageEachOtherInEitherDirection() {
        Conversation dm = new Conversation();
        dm.id = "d1";
        dm.type = ConversationType.DIRECT;
        dm.directKey = "alice:bob";
        when(conversations.findById("d1")).thenReturn(Optional.of(dm));
        when(members.existsByConversationIdAndUserId("d1", "alice")).thenReturn(true);
        when(members.existsByConversationIdAndUserId("d1", "bob")).thenReturn(true);
        when(blocks.eitherWay("alice", "bob")).thenReturn(true);
        when(blocks.eitherWay("bob", "alice")).thenReturn(true);
        for (String sender : List.of("alice", "bob")) {
            assertThatThrownBy(() -> chat.send(sender, "d1", "hi", "k9", null, null))
                    .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.FORBIDDEN));
        }
        verify(mongo, never()).insert(any(Message.class));
    }

    @Test
    void emptyMessageRejected() {
        assertThatThrownBy(() -> chat.send("alice", "c1", "   ", "k3", null, null)).isInstanceOf(AppException.class);
    }

    @Test
    void historyRejectsGarbageCursor() {
        assertThatThrownBy(() -> chat.history("alice", "c1", "not-an-id", null, 30))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.BAD_REQUEST));
    }

    private static ConversationMember member(String userId) {
        ConversationMember m = new ConversationMember();
        m.userId = userId;
        m.conversationId = "c1";
        return m;
    }
}
