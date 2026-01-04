package com.wilton.playground.notification.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.notification.domain.Notification;
import com.wilton.playground.notification.service.dto.CreateNotificationRequest;
import com.wilton.playground.notification.service.dto.RenderedNotification;
import com.wilton.playground.user.PlaygroundPrincipal;
import java.util.List;
import java.util.Set;
import org.springframework.data.domain.Window;

public interface NotificationService {
    Window<RenderedNotification> getNotifications(Scrollable scrollable, PlaygroundPrincipal principal);

    List<Notification> createNotification(List<CreateNotificationRequest> requests);

    List<RenderedNotification> readNotifications(Set<Long> ids, PlaygroundPrincipal principal);
}
