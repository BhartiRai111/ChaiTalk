package com.chaitalk.chat;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

import com.chaitalk.chat.ChatDtos.MessageDto;
import com.chaitalk.chat.ChatDtos.SearchHit;
import com.chaitalk.chat.ChatRepos.ConversationRepository;
import com.chaitalk.chat.ChatRepos.MemberRepository;
import com.chaitalk.chat.ChatRepos.MessageRepository;
import com.chaitalk.common.AppException;
import com.chaitalk.common.ErrorCode;
import com.chaitalk.files.FileService;
import com.chaitalk.realtime.RealtimeNotifier;
import com.chaitalk.workspace.Repos.WorkspaceMemberRepository;
import com.chaitalk.workspace.Role;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.TextCriteria;
import org.springframework.data.mongodb.core.query.TextQuery;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

/** Everything you can do to a message after it was sent: edit, delete, react, pin, plus search. */
@Service
public class MessageService {
    /** A fixed palette: keeps reaction keys safe for MongoDB field names and the UI predictable. */
    public static final Set<String> REACTIONS = Set.of("👍", "❤️", "😂", "🎉", "😮", "😢", "🙏", "✅");

    private final MessageRepository messages;
    private final ConversationRepository conversations;
    private final MemberRepository members;
    private final WorkspaceMemberRepository wsMembers;
    private final MongoTemplate mongo;
    private final MessageMapper mapper;
    private final RealtimeNotifier notifier;
    private final FileService files;

    public MessageService(MessageRepository messages, ConversationRepository conversations, MemberRepository members,
                          WorkspaceMemberRepository wsMembers, MongoTemplate mongo, MessageMapper mapper,
                          RealtimeNotifier notifier, FileService files) {
        this.messages = messages;
        this.conversations = conversations;
        this.members = members;
        this.wsMembers = wsMembers;
        this.mongo = mongo;
        this.mapper = mapper;
        this.notifier = notifier;
        this.files = files;
    }

    public MessageDto edit(String me, String messageId, String content) {
        Message m = load(me, messageId);
        if (!m.senderId.equals(me)) throw new AppException(ErrorCode.FORBIDDEN, "You can only edit your own messages");
        if (m.deleted) throw new AppException(ErrorCode.BAD_REQUEST, "Message was deleted");
        String text = content.trim();
        if (text.isEmpty() && m.attachments.isEmpty()) throw new AppException(ErrorCode.VALIDATION_FAILED, "Message cannot be empty");
        if (text.equals(m.content)) return mapper.toDto(m);
        m.content = text;
        m.editedAt = Instant.now();
        messages.save(m);
        refreshPreviewIfLast(m, text.isEmpty() ? "📎 " + m.attachments.get(0).name : cut(text));
        return publish(m);
    }

    /** Author can delete their own message; in channels, workspace owners/admins can moderate. */
    public MessageDto delete(String me, String messageId) {
        Message m = load(me, messageId);
        Conversation c = conversations.findById(m.conversationId).orElseThrow(this::notFound);
        boolean moderator = c.type == ConversationType.CHANNEL && wsMembers.findByWorkspaceIdAndUserId(c.workspaceId, me)
                .map(w -> w.role == Role.OWNER || w.role == Role.ADMIN).orElse(false);
        if (!m.senderId.equals(me) && !moderator) throw new AppException(ErrorCode.FORBIDDEN, "You cannot delete this message");
        if (m.deleted) return mapper.toDto(m);
        files.deleteAll(m.attachments);
        m.deleted = true;
        m.content = "";
        m.attachments = new java.util.ArrayList<>();
        m.reactions = new java.util.HashMap<>();
        m.pinned = false;
        messages.save(m);
        refreshPreviewIfLast(m, "Message deleted");
        return publish(m);
    }

    public MessageDto react(String me, String messageId, String emoji, boolean add) {
        if (!REACTIONS.contains(emoji)) throw new AppException(ErrorCode.VALIDATION_FAILED, "Unsupported reaction");
        Message m = load(me, messageId);
        if (m.deleted) throw new AppException(ErrorCode.BAD_REQUEST, "Message was deleted");
        Update u = add ? new Update().addToSet("reactions." + emoji, me) : new Update().pull("reactions." + emoji, me);
        mongo.updateFirst(query(where("id").is(messageId)), u, Message.class);
        return publish(messages.findById(messageId).orElseThrow());
    }

    public MessageDto pin(String me, String messageId, boolean pinned) {
        Message m = load(me, messageId);
        if (m.deleted) throw new AppException(ErrorCode.BAD_REQUEST, "Message was deleted");
        if (m.pinned == pinned) return mapper.toDto(m);
        m.pinned = pinned;
        m.pinnedBy = pinned ? me : null;
        m.pinnedAt = pinned ? Instant.now() : null;
        messages.save(m);
        return publish(m);
    }

    public List<MessageDto> pins(String me, String conversationId) {
        requireMember(conversationId, me);
        var q = query(where("conversationId").is(conversationId).and("pinned").is(true)).with(Sort.by(Sort.Direction.DESC, "pinnedAt"));
        return mapper.toDtos(mongo.find(q, Message.class));
    }

    /**
     * Full-text search across conversations the caller belongs to. Word-based (not substring): "meeting" finds
     * "Meeting!" but "meet" does not. Membership filter is part of the query, so nothing leaks from other rooms.
     */
    public List<SearchHit> search(String me, String text) {
        String term = text == null ? "" : text.trim();
        if (term.length() < 2) throw new AppException(ErrorCode.VALIDATION_FAILED, "Type at least 2 characters");
        List<String> mine = members.findByUserId(me).stream().map(x -> x.conversationId).toList();
        if (mine.isEmpty()) return List.of();
        TextQuery q = TextQuery.queryText(TextCriteria.forLanguage("none").matching(term)).sortByScore();
        q.addCriteria(where("conversationId").in(mine).and("deleted").ne(true));
        q.limit(30);
        List<Message> found = mongo.find(q, Message.class);
        return mapper.toDtos(found).stream().map(d -> new SearchHit(d, d.conversationId())).toList();
    }

    // ---------- helpers ----------

    private Message load(String me, String messageId) {
        Message m = messages.findById(messageId).orElseThrow(this::notFound);
        requireMember(m.conversationId, me);
        return m;
    }

    private void requireMember(String conversationId, String me) {
        if (!members.existsByConversationIdAndUserId(conversationId, me)) throw notFound();
    }

    private MessageDto publish(Message m) {
        MessageDto dto = mapper.toDto(m);
        notifier.toUsers(members.findByConversationId(m.conversationId).stream().map(x -> x.userId).toList(), "MESSAGE_UPDATED", dto);
        return dto;
    }

    private void refreshPreviewIfLast(Message m, String preview) {
        mongo.updateFirst(query(where("id").is(m.conversationId).and("lastMessageId").is(m.id)),
                new Update().set("lastMessagePreview", preview), Conversation.class);
    }

    private static String cut(String s) {
        return s.length() > 80 ? s.substring(0, 80) : s;
    }

    private AppException notFound() {
        return new AppException(ErrorCode.NOT_FOUND, "Message not found");
    }
}
