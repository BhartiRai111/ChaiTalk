package com.chaitalk.chat;

import com.chaitalk.chat.ChatDtos.*;
import com.chaitalk.chat.ChatRepos.MessageRepository;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** Message document -> API shape. Resolves reply previews for a whole page in one query (no N+1). */
@Component
public class MessageMapper {
    private final MessageRepository messages;

    public MessageMapper(MessageRepository messages) {
        this.messages = messages;
    }

    public MessageDto toDto(Message m) {
        return toDtos(List.of(m)).get(0);
    }

    public List<MessageDto> toDtos(List<Message> list) {
        Set<String> replyIds = list.stream().map(m -> m.replyToId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<String, Message> replied = replyIds.isEmpty() ? Map.of()
                : messages.findAllById(replyIds).stream().collect(Collectors.toMap(x -> x.id, Function.identity()));
        // Map.of().get(null) throws, so only look up messages that actually are replies.
        return list.stream().map(m -> map(m, m.replyToId == null ? null : replied.get(m.replyToId))).toList();
    }

    private static MessageDto map(Message m, Message reply) {
        Map<String, List<String>> reactions = new LinkedHashMap<>();
        if (!m.deleted && m.reactions != null) {
            m.reactions.forEach((emoji, users) -> {
                if (users != null && !users.isEmpty()) reactions.put(emoji, new ArrayList<>(users));
            });
        }
        List<AttachmentDto> files = m.deleted || m.attachments == null ? List.of()
                : m.attachments.stream().map(a -> new AttachmentDto(a.id, a.name, a.contentType, a.size)).toList();
        ReplyPreview preview = reply == null ? null
                : new ReplyPreview(reply.id, reply.senderId, reply.deleted ? "" : snippet(reply), reply.deleted);
        return new MessageDto(m.id, m.conversationId, m.senderId, m.clientMessageId, m.deleted ? "" : m.content,
                m.createdAt, m.replyToId, preview, m.editedAt, m.deleted, m.pinned && !m.deleted, m.pinnedBy,
                reactions, files);
    }

    static String snippet(Message m) {
        String text = m.content == null ? "" : m.content;
        if (text.isBlank() && m.attachments != null && !m.attachments.isEmpty()) return "📎 " + m.attachments.get(0).name;
        return text.length() > 100 ? text.substring(0, 100) : text;
    }
}
