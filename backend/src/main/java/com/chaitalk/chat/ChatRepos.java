package com.chaitalk.chat;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.mongodb.repository.MongoRepository;

public final class ChatRepos {
    private ChatRepos() {}

    public interface ConversationRepository extends MongoRepository<Conversation, String> {
        Optional<Conversation> findByDirectKey(String directKey);

        List<Conversation> findByWorkspaceIdAndType(String workspaceId, ConversationType type);

        Optional<Conversation> findByWorkspaceIdAndTypeAndName(String workspaceId, ConversationType type, String name);
    }

    public interface MemberRepository extends MongoRepository<ConversationMember, String> {
        Optional<ConversationMember> findByConversationIdAndUserId(String conversationId, String userId);

        boolean existsByConversationIdAndUserId(String conversationId, String userId);

        List<ConversationMember> findByUserId(String userId);

        List<ConversationMember> findByConversationId(String conversationId);

        List<ConversationMember> findByUserIdAndConversationIdIn(String userId, Collection<String> conversationIds);

        void deleteByConversationIdAndUserId(String conversationId, String userId);
    }

    public interface MessageRepository extends MongoRepository<Message, String> {
        Optional<Message> findByConversationIdAndSenderIdAndClientMessageId(String conversationId, String senderId, String clientMessageId);
    }
}
