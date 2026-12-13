package com.chaitalk.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.chaitalk.chat.ChatRepos.*;
import com.chaitalk.common.AppException;
import com.chaitalk.common.ErrorCode;
import com.chaitalk.files.FileService;
import com.chaitalk.realtime.RealtimeNotifier;
import com.chaitalk.workspace.Repos.WorkspaceMemberRepository;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;

class MessageServiceTest {
    MessageRepository messages = mock(MessageRepository.class);
    ConversationRepository conversations = mock(ConversationRepository.class);
    MemberRepository members = mock(MemberRepository.class);
    MongoTemplate mongo = mock(MongoTemplate.class);
    RealtimeNotifier notifier = mock(RealtimeNotifier.class);
    FileService files = mock(FileService.class);
    MessageService svc;
    Message msg;

    @BeforeEach
    void setUp() {
        svc = new MessageService(messages, conversations, members, mock(WorkspaceMemberRepository.class), mongo,
                new MessageMapper(messages), notifier, files);
        msg = new Message();
        msg.id = "507f1f77bcf86cd799439011";
        msg.conversationId = "c1";
        msg.senderId = "alice";
        msg.content = "hello";
        when(messages.findById(msg.id)).thenReturn(Optional.of(msg));
        when(members.existsByConversationIdAndUserId("c1", "alice")).thenReturn(true);
        when(members.existsByConversationIdAndUserId("c1", "bob")).thenReturn(true);
        ConversationMember a = new ConversationMember(), b = new ConversationMember();
        a.userId = "alice"; b.userId = "bob";
        when(members.findByConversationId("c1")).thenReturn(List.of(a, b));
        Conversation c = new Conversation();
        c.id = "c1"; c.type = ConversationType.GROUP;
        when(conversations.findById("c1")).thenReturn(Optional.of(c));
    }

    @Test
    void authorEditsAndEveryoneIsNotified() {
        var dto = svc.edit("alice", msg.id, "  hello world ");
        assertThat(dto.content()).isEqualTo("hello world");
        assertThat(dto.editedAt()).isNotNull();
        verify(notifier).toUsers(List.of("alice", "bob"), "MESSAGE_UPDATED", dto);
    }

    @Test
    void othersCannotEditOrDelete() {
        assertThatThrownBy(() -> svc.edit("bob", msg.id, "hacked")).isInstanceOfSatisfying(AppException.class,
                e -> assertThat(e.code()).isEqualTo(ErrorCode.FORBIDDEN));
        assertThatThrownBy(() -> svc.delete("bob", msg.id)).isInstanceOfSatisfying(AppException.class,
                e -> assertThat(e.code()).isEqualTo(ErrorCode.FORBIDDEN));
        assertThat(msg.content).isEqualTo("hello");
    }

    @Test
    void nonMemberSeesNotFound() {
        assertThatThrownBy(() -> svc.pin("mallory", msg.id, true)).isInstanceOfSatisfying(AppException.class,
                e -> assertThat(e.code()).isEqualTo(ErrorCode.NOT_FOUND));
    }

    @Test
    void deleteWipesContentFilesReactionsAndPin() {
        msg.pinned = true;
        msg.reactions.put("👍", new java.util.HashSet<>(List.of("bob")));
        var dto = svc.delete("alice", msg.id);
        assertThat(dto.deleted()).isTrue();
        assertThat(dto.content()).isEmpty();
        assertThat(dto.reactions()).isEmpty();
        assertThat(dto.pinned()).isFalse();
        verify(files).deleteAll(any());
    }

    @Test
    void onlyPaletteReactionsAllowed() {
        assertThatThrownBy(() -> svc.react("bob", msg.id, "<script>", true)).isInstanceOfSatisfying(AppException.class,
                e -> assertThat(e.code()).isEqualTo(ErrorCode.VALIDATION_FAILED));
        assertThatThrownBy(() -> svc.react("bob", msg.id, "a.b", true)).isInstanceOf(AppException.class);
        svc.react("bob", msg.id, "👍", true);
        verify(mongo).updateFirst(any(), any(), eq(Message.class));
    }

    @Test
    void cannotEditDeletedMessage() {
        msg.deleted = true;
        assertThatThrownBy(() -> svc.edit("alice", msg.id, "x")).isInstanceOf(AppException.class);
    }

    @Test
    void searchNeedsTwoCharacters() {
        assertThatThrownBy(() -> svc.search("alice", "a")).isInstanceOf(AppException.class);
    }
}
