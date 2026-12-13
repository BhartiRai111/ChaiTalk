package com.chaitalk.chat;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

import com.chaitalk.chat.ChatDtos.*;
import com.chaitalk.chat.ChatRepos.*;
import com.chaitalk.block.BlockService;
import com.chaitalk.common.AppException;
import com.chaitalk.common.ErrorCode;
import com.chaitalk.files.FileService;
import com.chaitalk.notify.NotificationService;
import com.chaitalk.realtime.RealtimeNotifier;
import com.chaitalk.user.User;
import com.chaitalk.user.UserDto;
import com.chaitalk.user.UserRepository;
import com.chaitalk.workspace.Repos.WorkspaceMemberRepository;
import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

@Service
public class ChatService {
    private static final Pattern CHANNEL_NAME = Pattern.compile("^[a-z0-9][a-z0-9-]{0,39}$");

    private final ConversationRepository conversations;
    private final MemberRepository members;
    private final MessageRepository messages;
    private final UserRepository users;
    private final WorkspaceMemberRepository wsMembers;
    private final MongoTemplate mongo;
    private final RealtimeNotifier notifier;
    private final MessageMapper mapper;
    private final FileService fileService;
    private final BlockService blocks;
    private final NotificationService notifications;

    public ChatService(ConversationRepository conversations, MemberRepository members, MessageRepository messages,
                       UserRepository users, WorkspaceMemberRepository wsMembers, MongoTemplate mongo,
                       RealtimeNotifier notifier, MessageMapper mapper, FileService fileService,
                       BlockService blocks, NotificationService notifications) {
        this.conversations = conversations;
        this.members = members;
        this.messages = messages;
        this.users = users;
        this.wsMembers = wsMembers;
        this.mongo = mongo;
        this.notifier = notifier;
        this.mapper = mapper;
        this.fileService = fileService;
        this.blocks = blocks;
        this.notifications = notifications;
    }

    // ===================== access checks =====================

    /** 404 (not 403) for non-members so private conversations cannot be probed. */
    public Conversation requireMember(String conversationId, String userId) {
        Conversation c = conversations.findById(conversationId).orElseThrow(this::notFound);
        if (!members.existsByConversationIdAndUserId(conversationId, userId)) throw notFound();
        return c;
    }

    public List<String> memberIds(String conversationId) {
        return members.findByConversationId(conversationId).stream().map(m -> m.userId).toList();
    }

    // ===================== DMs and groups =====================

    public Conversation getOrCreateDm(String me, String otherId) {
        if (me.equals(otherId)) throw new AppException(ErrorCode.BAD_REQUEST, "You cannot message yourself");
        User other = users.findById(otherId).filter(u -> u.emailVerified)
                .orElseThrow(() -> new AppException(ErrorCode.NOT_FOUND, "User not found"));
        if (blocks.eitherWay(me, other.id)) throw new AppException(ErrorCode.FORBIDDEN, "You can't message this user");
        String key = me.compareTo(other.id) < 0 ? me + ":" + other.id : other.id + ":" + me;
        Optional<Conversation> existing = conversations.findByDirectKey(key);
        if (existing.isPresent()) return existing.get();
        Conversation c = new Conversation();
        c.type = ConversationType.DIRECT;
        c.directKey = key;
        c.createdBy = me;
        try {
            c = conversations.save(c);
        } catch (DuplicateKeyException race) {
            return conversations.findByDirectKey(key).orElseThrow();
        }
        addMember(c.id, me, null);
        addMember(c.id, other.id, null);
        notifier.toUsers(List.of(other.id), "CONVERSATIONS_CHANGED", Map.of("conversationId", c.id));
        return c;
    }

    public Conversation createGroup(String me, String name, List<String> memberIds) {
        Set<String> ids = new LinkedHashSet<>(memberIds);
        ids.remove(me);
        if (ids.size() < 2) throw new AppException(ErrorCode.BAD_REQUEST, "A group needs at least 3 people (use a DM for 2)");
        if (users.findAllById(ids).size() != ids.size()) throw new AppException(ErrorCode.NOT_FOUND, "User not found");
        Conversation c = new Conversation();
        c.type = ConversationType.GROUP;
        c.name = name.trim();
        c.createdBy = me;
        c = conversations.save(c);
        addMember(c.id, me, null);
        for (String id : ids) addMember(c.id, id, null);
        notifier.toUsers(ids, "CONVERSATIONS_CHANGED", Map.of("conversationId", c.id));
        return c;
    }

    // ===================== channels =====================

    public Conversation createChannel(String me, String workspaceId, String name, boolean privateChannel) {
        requireWorkspaceMember(workspaceId, me);
        String n = name.trim().toLowerCase();
        if (!CHANNEL_NAME.matcher(n).matches()) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "Channel name: lowercase letters, digits and dashes only");
        }
        if (conversations.findByWorkspaceIdAndTypeAndName(workspaceId, ConversationType.CHANNEL, n).isPresent()) {
            throw new AppException(ErrorCode.CONFLICT, "A channel named #" + n + " already exists");
        }
        Conversation c = new Conversation();
        c.type = ConversationType.CHANNEL;
        c.workspaceId = workspaceId;
        c.name = n;
        c.privateChannel = privateChannel;
        c.createdBy = me;
        c = conversations.save(c);
        addMember(c.id, me, null);
        return c;
    }

    public List<ConversationDto> listChannels(String me, String workspaceId) {
        requireWorkspaceMember(workspaceId, me);
        List<Conversation> all = conversations.findByWorkspaceIdAndType(workspaceId, ConversationType.CHANNEL);
        Map<String, ConversationMember> mine = membersByConversation(me, all);
        Set<String> muted = notifications.mutedConversations(me);
        return all.stream()
                .filter(c -> !c.privateChannel || mine.containsKey(c.id))
                .sorted(Comparator.comparing(c -> c.name))
                .map(c -> toDto(c, mine.get(c.id), null, false, muted.contains(c.id))).toList();
    }

    public void joinChannel(String me, String conversationId) {
        Conversation c = conversations.findById(conversationId).orElseThrow(this::notFound);
        if (c.type != ConversationType.CHANNEL || c.privateChannel) throw notFound();
        requireWorkspaceMember(c.workspaceId, me);
        addMember(c.id, me, c.lastMessageId);
    }

    /** Used when someone accepts a workspace invite: they land in #general. */
    public void joinGeneral(String workspaceId, String userId) {
        conversations.findByWorkspaceIdAndTypeAndName(workspaceId, ConversationType.CHANNEL, "general")
                .ifPresent(c -> addMember(c.id, userId, c.lastMessageId));
    }

    public void leaveChannel(String me, String conversationId) {
        Conversation c = requireMember(conversationId, me);
        if (c.type != ConversationType.CHANNEL) throw new AppException(ErrorCode.BAD_REQUEST, "Not a channel");
        if ("general".equals(c.name)) throw new AppException(ErrorCode.BAD_REQUEST, "You cannot leave #general");
        members.deleteByConversationIdAndUserId(conversationId, me);
    }

    public void addToChannel(String me, String conversationId, String userId) {
        Conversation c = requireMember(conversationId, me);
        if (c.type != ConversationType.CHANNEL) throw new AppException(ErrorCode.BAD_REQUEST, "Not a channel");
        if (!wsMembers.existsByWorkspaceIdAndUserId(c.workspaceId, userId)) {
            throw new AppException(ErrorCode.BAD_REQUEST, "User is not in this workspace");
        }
        addMember(c.id, userId, c.lastMessageId);
        notifier.toUsers(List.of(userId), "CONVERSATIONS_CHANGED", Map.of("conversationId", c.id));
    }

    // ===================== listing =====================

    public List<ConversationDto> myConversations(String me) {
        List<ConversationMember> mine = members.findByUserId(me);
        Map<String, ConversationMember> byConv = mine.stream().collect(Collectors.toMap(m -> m.conversationId, Function.identity()));
        List<Conversation> convs = conversations.findAllById(byConv.keySet());

        Set<String> peerIds = new HashSet<>();
        for (Conversation c : convs) {
            if (c.type == ConversationType.DIRECT) peerIds.add(peerOf(c, me));
        }
        Map<String, User> peers = users.findAllById(peerIds).stream().collect(Collectors.toMap(u -> u.id, Function.identity()));

        Set<String> blockedByMe = blocks.blockedBy(me);
        Set<String> muted = notifications.mutedConversations(me);
        return convs.stream()
                .map(c -> toDto(c, byConv.get(c.id), c.type == ConversationType.DIRECT ? peers.get(peerOf(c, me)) : null,
                        c.type == ConversationType.DIRECT && blockedByMe.contains(peerOf(c, me)), muted.contains(c.id)))
                .sorted(Comparator.comparing((ConversationDto d) -> d.lastMessageAt() == null ? Instant.EPOCH : d.lastMessageAt()).reversed())
                .toList();
    }

    public List<MemberDto> membersOf(String me, String conversationId) {
        requireMember(conversationId, me);
        List<ConversationMember> list = members.findByConversationId(conversationId);
        Map<String, User> byId = users.findAllById(list.stream().map(m -> m.userId).toList()).stream()
                .collect(Collectors.toMap(u -> u.id, Function.identity()));
        return list.stream().map(m -> {
            User u = byId.get(m.userId);
            return new MemberDto(m.userId, u == null ? "?" : u.name, u == null ? null : u.avatarFileId,
                    m.lastReadMessageId, m.lastDeliveredMessageId);
        }).toList();
    }

    // ===================== messages =====================

    /** Idempotent: sending the same clientMessageId again returns the stored message and broadcasts nothing. */
    public MessageDto send(String me, String conversationId, String content, String clientMessageId,
                           String replyToId, List<String> attachmentIds) {
        Conversation conv = requireMember(conversationId, me);
        if (conv.type == ConversationType.DIRECT && blocks.eitherWay(me, peerOf(conv, me))) {
            throw new AppException(ErrorCode.FORBIDDEN, "You can't message this user");
        }
        String text = content == null ? "" : content.trim();
        boolean hasFiles = attachmentIds != null && !attachmentIds.isEmpty();
        if (text.isEmpty() && !hasFiles) throw new AppException(ErrorCode.VALIDATION_FAILED, "Message cannot be empty");
        if (text.length() > 4000) throw new AppException(ErrorCode.VALIDATION_FAILED, "Message too long");

        Optional<Message> dup = messages.findByConversationIdAndSenderIdAndClientMessageId(conversationId, me, clientMessageId);
        if (dup.isPresent()) return mapper.toDto(dup.get());

        if (replyToId != null && !messages.findById(replyToId).filter(r -> r.conversationId.equals(conversationId)).isPresent()) {
            throw new AppException(ErrorCode.BAD_REQUEST, "Reply target not found in this conversation");
        }

        Message m = new Message();
        m.conversationId = conversationId;
        m.senderId = me;
        m.clientMessageId = clientMessageId;
        m.content = text;
        m.replyToId = replyToId;
        m.attachments = fileService.claim(me, conversationId, attachmentIds);
        // Atomic, per conversation: concurrent sends (even on different servers) get distinct, increasing numbers.
        Conversation seqHolder = mongo.findAndModify(query(where("id").is(conversationId)), new Update().inc("seq", 1),
                FindAndModifyOptions.options().returnNew(true), Conversation.class);
        m.id = conversationId + ":" + String.format("%012d", seqHolder.seq);
        try {
            mongo.insert(m); // insert, not save(): an existing id must fail rather than silently overwrite
        } catch (DuplicateKeyException race) {
            return mapper.toDto(messages.findByConversationIdAndSenderIdAndClientMessageId(conversationId, me, clientMessageId).orElseThrow());
        }

        String preview = !text.isEmpty() ? (text.length() > 80 ? text.substring(0, 80) : text) : "📎 " + m.attachments.get(0).name;
        mongo.updateFirst(query(where("id").is(conversationId)),
                new Update().set("lastMessageId", m.id).set("lastMessageAt", m.createdAt).set("lastMessagePreview", preview),
                Conversation.class);
        // Counter, not COUNT(): O(members) writes per message instead of O(messages) reads per page load.
        mongo.updateMulti(query(where("conversationId").is(conversationId).and("userId").ne(me)),
                new Update().inc("unreadCount", 1), ConversationMember.class);
        mongo.updateFirst(query(where("conversationId").is(conversationId).and("userId").is(me)),
                new Update().set("lastReadMessageId", m.id).set("unreadCount", 0), ConversationMember.class);

        MessageDto dto = mapper.toDto(m);
        List<String> everyone = memberIds(conversationId);
        notifier.toUsers(everyone, "MESSAGE_NEW", dto);
        try {
            notifications.onMessage(conv, m, everyone);
        } catch (RuntimeException e) {
            // a notification problem must never fail the send; the message is already stored and delivered
            org.slf4j.LoggerFactory.getLogger(ChatService.class).warn("Notification failed: {}", e.getMessage());
        }
        return dto;
    }

    public MessagePage history(String me, String conversationId, String before, String after, int limit) {
        requireMember(conversationId, me);
        int size = Math.max(1, Math.min(limit, 100));
        Query q = new Query(where("conversationId").is(conversationId));
        boolean ascending = after != null;
        if (ascending) {
            q.addCriteria(where("id").gt(checkId(after))).with(Sort.by(Sort.Direction.ASC, "id"));
        } else {
            if (before != null) q.addCriteria(where("id").lt(checkId(before)));
            q.with(Sort.by(Sort.Direction.DESC, "id"));
        }
        q.limit(size + 1);
        List<Message> found = new ArrayList<>(mongo.find(q, Message.class));
        boolean hasMore = found.size() > size;
        if (hasMore) found = found.subList(0, size);
        if (!ascending) Collections.reverse(found);
        return new MessagePage(mapper.toDtos(found), hasMore);
    }

    public void markRead(String me, String conversationId, String messageId) {
        Conversation conv = requireMember(conversationId, me);
        checkId(messageId);
        Message msg = messages.findById(messageId).filter(x -> x.conversationId.equals(conversationId))
                .orElseThrow(() -> new AppException(ErrorCode.BAD_REQUEST, "Unknown message"));
        ConversationMember cm = members.findByConversationIdAndUserId(conversationId, me).orElseThrow(this::notFound);
        if (cm.lastReadMessageId != null && cm.lastReadMessageId.compareTo(msg.id) >= 0) return; // never move backwards

        int unread = msg.id.equals(conv.lastMessageId) ? 0 : (int) mongo.count(
                query(where("conversationId").is(conversationId).and("id").gt(msg.id).and("senderId").ne(me)), Message.class);
        mongo.updateFirst(query(where("conversationId").is(conversationId).and("userId").is(me)),
                new Update().set("lastReadMessageId", msg.id).set("unreadCount", unread), ConversationMember.class);
        notifier.toUsers(memberIds(conversationId), "READ",
                Map.of("conversationId", conversationId, "userId", me, "messageId", msg.id, "unreadCount", unread));
    }

    /** Delivered ticks exist only for DMs: tracking it per member in groups is too costly for what it tells you. */
    public void markDelivered(String me, String conversationId, String messageId) {
        Conversation conv = requireMember(conversationId, me);
        if (conv.type != ConversationType.DIRECT) return;
        checkId(messageId);
        ConversationMember cm = members.findByConversationIdAndUserId(conversationId, me).orElseThrow(this::notFound);
        if (cm.lastDeliveredMessageId != null && cm.lastDeliveredMessageId.compareTo(messageId) >= 0) return;
        mongo.updateFirst(query(where("conversationId").is(conversationId).and("userId").is(me)),
                new Update().set("lastDeliveredMessageId", messageId), ConversationMember.class);
        notifier.toUsers(memberIds(conversationId).stream().filter(id -> !id.equals(me)).toList(), "DELIVERED",
                Map.of("conversationId", conversationId, "userId", me, "messageId", messageId));
    }

    public void typing(String me, String conversationId, boolean typing) {
        requireMember(conversationId, me);
        notifier.toUsers(memberIds(conversationId).stream().filter(id -> !id.equals(me)).toList(), "TYPING",
                Map.of("conversationId", conversationId, "userId", me, "typing", typing));
    }

    // ===================== helpers =====================

    private void addMember(String conversationId, String userId, String lastReadMessageId) {
        ConversationMember m = new ConversationMember();
        m.conversationId = conversationId;
        m.userId = userId;
        m.lastReadMessageId = lastReadMessageId;
        try {
            members.save(m);
        } catch (DuplicateKeyException alreadyMember) {
            // joining twice is a no-op
        }
    }

    private void requireWorkspaceMember(String workspaceId, String userId) {
        if (workspaceId == null || !wsMembers.existsByWorkspaceIdAndUserId(workspaceId, userId)) throw notFound();
    }

    private Map<String, ConversationMember> membersByConversation(String me, List<Conversation> convs) {
        return members.findByUserIdAndConversationIdIn(me, convs.stream().map(c -> c.id).toList()).stream()
                .collect(Collectors.toMap(m -> m.conversationId, Function.identity()));
    }

    private static String peerOf(Conversation c, String me) {
        String[] ids = c.directKey.split(":");
        return ids[0].equals(me) ? ids[1] : ids[0];
    }

    private static ConversationDto toDto(Conversation c, ConversationMember cm, User peer, boolean blockedByMe, boolean muted) {
        return new ConversationDto(c.id, c.type, c.workspaceId, c.name, c.privateChannel, c.lastMessageAt,
                c.lastMessagePreview, cm == null ? 0 : cm.unreadCount, cm == null ? null : cm.lastReadMessageId,
                peer == null ? null : UserDto.of(peer), cm != null, blockedByMe, muted);
    }

    private static final Pattern MESSAGE_ID = Pattern.compile("^[0-9a-f]{24}:\\d{12}$");

    private static String checkId(String id) {
        if (!MESSAGE_ID.matcher(id).matches()) throw new AppException(ErrorCode.BAD_REQUEST, "Invalid message id");
        return id;
    }

    private AppException notFound() {
        return new AppException(ErrorCode.NOT_FOUND, "Conversation not found");
    }
}
