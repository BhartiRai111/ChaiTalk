package com.chaitalk.chat;

import com.chaitalk.user.UserDto;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.Map;

public final class ChatDtos {
    private ChatDtos() {}

    public record ConversationDto(String id, ConversationType type, String workspaceId, String name,
                                  boolean privateChannel, Instant lastMessageAt, String lastMessagePreview,
                                  int unreadCount, String lastReadMessageId, UserDto peer, boolean joined,
                                  boolean blockedByMe, boolean muted) {}

    public record AttachmentDto(String id, String name, String contentType, long size) {}

    public record ReplyPreview(String id, String senderId, String snippet, boolean deleted) {}

    public record MessageDto(String id, String conversationId, String senderId, String clientMessageId,
                             String content, Instant createdAt, String replyToId, ReplyPreview replyPreview,
                             Instant editedAt, boolean deleted, boolean pinned, String pinnedBy,
                             Map<String, List<String>> reactions, List<AttachmentDto> attachments) {}

    public record MessagePage(List<MessageDto> messages, boolean hasMore) {}

    public record MemberDto(String userId, String name, String avatarFileId, String lastReadMessageId, String lastDeliveredMessageId) {}

    public record SendMessageRequest(@NotBlank String conversationId, @Size(max = 4000) String content,
                                     @NotBlank @Size(max = 64) String clientMessageId, String replyToId,
                                     @Size(max = 5) List<String> attachmentIds) {}

    public record RestSendRequest(@Size(max = 4000) String content, @NotBlank @Size(max = 64) String clientMessageId,
                                  String replyToId, @Size(max = 5) List<String> attachmentIds) {}

    public record EditRequest(@NotBlank @Size(max = 4000) String content) {}

    public record SearchHit(MessageDto message, String conversationId) {}

    public record ReadRequest(@NotBlank String messageId) {}

    public record DmRequest(@NotBlank String userId) {}

    public record GroupRequest(@NotBlank @Size(max = 60) String name, @NotEmpty List<String> memberIds) {}

    public record ChannelRequest(@NotBlank @Size(max = 40) String name, boolean privateChannel) {}

    public record AddMemberRequest(@NotBlank String userId) {}
}
