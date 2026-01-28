package com.wilton.playground.notification.repository;

import com.wilton.playground.notification.domain.Notification;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;

public interface NotificationRepository extends JpaRepository<Notification, Long> {
    Window<Notification> findByUser_Id(String userId, ScrollPosition position, Limit limit, Sort sort);

    Window<Notification> findByIdInAndUser_Id(
            Collection<Long> ids, String userId, ScrollPosition position, Limit limit, Sort sort);

    List<Notification> findByIdInAndUser_Id(Set<Long> ids, String userId);
}
