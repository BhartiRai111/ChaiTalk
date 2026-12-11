package com.chaitalk.chat;

import com.chaitalk.user.UserDto;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;

public final class ChatDtos {
    private ChatDtos() {}

    public record ConversationDto(String id, ConversationType type, String workspaceId, String name,
                                  boolean privateChannel, Instant lastMessageAt, String lastMessagePreview,
                                  int unreadCount, String lastReadMessageId, UserDto peer, boolean joined) {}

    public record MessageDto(String id, String conversationId, String senderId, String clientMessageId,
                             String content, Instant createdAt) {
        public static MessageDto of(Message m) {
            return new MessageDto(m.id, m.conversationId, m.senderId, m.clientMessageId, m.content, m.createdAt);
        }
    }

    public record MessagePage(List<MessageDto> messages, boolean hasMore) {}

    public record MemberDto(String userId, String name, String lastReadMessageId, String lastDeliveredMessageId) {}

    public record SendMessageRequest(@NotBlank String conversationId, @NotBlank @Size(max = 4000) String content,
                                     @NotBlank @Size(max = 64) String clientMessageId) {}

    public record RestSendRequest(@NotBlank @Size(max = 4000) String content,
                                  @NotBlank @Size(max = 64) String clientMessageId) {}

    public record ReadRequest(@NotBlank String messageId) {}

    public record DmRequest(@NotBlank String userId) {}

    public record GroupRequest(@NotBlank @Size(max = 60) String name, @NotEmpty List<String> memberIds) {}

    public record ChannelRequest(@NotBlank @Size(max = 40) String name, boolean privateChannel) {}

    public record AddMemberRequest(@NotBlank String userId) {}
}
