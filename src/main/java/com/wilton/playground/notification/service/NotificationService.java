package com.wilton.playground.notification.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.notification.domain.Notification;
import com.wilton.playground.notification.service.dto.CreateNotificationRequest;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.service.BlockedUserContext;
import java.util.List;
import java.util.Set;
import org.springframework.data.domain.Window;

public interface NotificationService {
    Window<Notification> getNotifications(
            Scrollable scrollable, PlaygroundPrincipal principal, BlockedUserContext blockedUserContext);

    Window<Notification> getNotifications(
            Set<Long> ids, Scrollable scrollable, PlaygroundPrincipal principal, BlockedUserContext blockedUserContext);

    void createNotification(CreateNotificationRequest request, PlaygroundPrincipal principal);

    void createNotification(List<CreateNotificationRequest> requests, PlaygroundPrincipal principal);

    /**
     * Marks notifications as read
     * @param ids
     * @param principal
     * @return
     */
    List<Notification> readNotifications(Set<Long> ids, PlaygroundPrincipal principal);
}
