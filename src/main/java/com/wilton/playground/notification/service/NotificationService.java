package com.wilton.playground.notification.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.notification.domain.Notification;
import java.util.List;
import java.util.Set;
import org.springframework.data.domain.Window;

public interface NotificationService {
    Window<Notification> getNotifications(Scrollable scrollable, PlaygroundPrincipal principal);

    Window<Notification> getNotifications(Set<Long> ids, Scrollable scrollable, PlaygroundPrincipal principal);

    /**
     * Marks notifications as read
     * @param ids
     * @param principal
     * @return
     */
    List<Notification> readNotifications(Set<Long> ids, PlaygroundPrincipal principal);
}
