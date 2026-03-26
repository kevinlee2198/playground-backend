package com.wilton.playground.notification.repository;

import com.wilton.playground.notification.domain.Notification;
import java.util.Collection;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface NotificationRepository extends JpaRepository<Notification, Long> {
    Window<Notification> findByUser_Id(String userId, ScrollPosition position, Limit limit, Sort sort);

    Window<Notification> findByIdInAndUser_Id(
            Collection<Long> ids, String userId, ScrollPosition position, Limit limit, Sort sort);

    /**
     * Delete unread FOLLOW_REQUEST_RECEIVED notifications for a specific requester→target pair.
     * Used for spam prevention when cancelling a follow request. Native query needed to access JSON token_map field.
     */
    @Modifying
    @Query(
            value = "DELETE FROM notification WHERE template = 'FOLLOW_REQUEST_RECEIVED' "
                    + "AND user_id = :targetId AND is_read = false "
                    + "AND token_map->>'requesterId' = :requesterId",
            nativeQuery = true)
    void deleteUnreadFollowRequestReceivedNotifications(
            @Param("targetId") String targetId, @Param("requesterId") String requesterId);
}
