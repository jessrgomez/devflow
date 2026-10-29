package com.devflow.notification;

import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface NotificationRepository extends JpaRepository<Notification, String> {

    List<Notification> findByUserIdOrderByCreatedAtDesc(String userId);

    @Query("select n.id from Notification n where n.userId = :userId and n.read = false and n.id in :ids")
    List<String> findUnreadIds(String userId, Collection<String> ids);

    @Modifying
    @Query("update Notification n set n.read = true where n.id in :ids")
    void markRead(Collection<String> ids);

    /** Reading a conversation also reads the user's notifications about messages in it. */
    @Modifying
    @Query("""
            update Notification n set n.read = true
            where n.userId = :userId and n.read = false and n.subject.type = 'message'
              and n.subject.conversationType = :conversationType and n.subject.conversationId = :conversationId""")
    void markConversationRead(String userId, String conversationType, String conversationId);
}
