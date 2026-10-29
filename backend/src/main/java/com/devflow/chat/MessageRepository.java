package com.devflow.chat;

import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface MessageRepository extends JpaRepository<Message, String> {

    /** Per conversation: message count, newest message, and messages by others since the user's read marker. */
    record ConversationStats(String conversationType, String conversationId, Long messageCount,
            Instant lastMessageAt, Long unreadCount) {
    }

    /** Per conversation: unread messages that mention the user. */
    record MentionCount(String conversationType, String conversationId, Long count) {
    }

    List<Message> findByConversationTypeAndConversationIdOrderByCreatedAtAsc(String conversationType,
            String conversationId);

    @Query("""
            select new com.devflow.chat.MessageRepository$ConversationStats(
                m.conversationType, m.conversationId, count(m), max(m.createdAt),
                sum(case when m.authorId <> :userId and (r.lastReadAt is null or m.createdAt > r.lastReadAt)
                    then 1 else 0 end))
            from Message m
            left join ReadMarker r on r.userId = :userId and r.conversationType = m.conversationType
                and r.conversationId = m.conversationId
            where m.projectId = :projectId
            group by m.conversationType, m.conversationId""")
    List<ConversationStats> findStats(String projectId, String userId);

    @Query("""
            select new com.devflow.chat.MessageRepository$MentionCount(m.conversationType, m.conversationId, count(m))
            from Message m join m.mentionIds mentioned
            left join ReadMarker r on r.userId = :userId and r.conversationType = m.conversationType
                and r.conversationId = m.conversationId
            where m.projectId = :projectId and mentioned = :userId and m.authorId <> :userId
                and (r.lastReadAt is null or m.createdAt > r.lastReadAt)
            group by m.conversationType, m.conversationId""")
    List<MentionCount> findUnreadMentions(String projectId, String userId);
}
