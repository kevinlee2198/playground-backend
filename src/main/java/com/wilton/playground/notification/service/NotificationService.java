package com.wilton.playground.notification.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.notification.domain.Notification;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Window;

public interface NotificationService {
    Window<Notification> getNotifications(Scrollable scrollable, PlaygroundPrincipal principal);

    Optional<Notification> getNotification(Long id, PlaygroundPrincipal principal);

    int countUnread(PlaygroundPrincipal principal);

    void readNotifications(Instant upTo, PlaygroundPrincipal principal);

    boolean hasToldAnybodyOf(UUID causeId);
}
