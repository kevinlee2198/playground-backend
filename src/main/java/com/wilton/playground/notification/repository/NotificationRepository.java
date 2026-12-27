package com.wilton.playground.notification.repository;

import com.wilton.playground.notification.domain.Notification;
import java.time.Instant;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface NotificationRepository extends JpaRepository<Notification, Long> {
    Window<Notification> findByUser_Id(Long userId, ScrollPosition position, Limit limit, Sort sort);

    Optional<Notification> findByIdAndUser_Id(Long id, Long userId);

    int countByUser_IdAndIsReadFalse(Long userId);

    @Modifying
    @Query("UPDATE Notification n SET n.isRead = true, "
            + "n.lastModifiedDate = instant, n.lastModifiedBy = :userId "
            + "WHERE n.user.id = :userId AND n.isRead = false AND n.createdDate <= :upTo")
    int readUpTo(@Param("userId") Long userId, @Param("upTo") Instant upTo);

    @Modifying
    @Query(
            value = "DELETE FROM notification WHERE template = 'FOLLOW_REQUEST_RECEIVED' "
                    + "AND user_id = :targetId "
                    + "AND token_map->>'requesterId' = CAST(:requesterId AS text)",
            nativeQuery = true)
    int deleteFollowRequestReceivedNotifications(
            @Param("targetId") Long targetId, @Param("requesterId") Long requesterId);
}
