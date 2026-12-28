package com.wilton.playground.notification.service.impl;

import com.wilton.playground.notification.domain.Notification;
import com.wilton.playground.notification.domain.NotificationTemplate;
import com.wilton.playground.notification.repository.NotificationRepository;
import com.wilton.playground.notification.service.NotificationEventPublisher;
import com.wilton.playground.notification.service.dto.CreateNotificationRequest;
import com.wilton.playground.notification.service.dto.event.NotificationEvent;
import com.wilton.playground.notification.service.impl.dto.CreateNotificationApplicationEvent;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

@Component
class NotificationEventListener {
    private final NotificationRepository notificationRepository;
    private final NotificationEventPublisher notificationEventPublisher;
    private final PlaygroundUserRepository playgroundUserRepository;

    @Autowired
    NotificationEventListener(
            NotificationRepository notificationRepository,
            NotificationEventPublisher notificationEventPublisher,
            PlaygroundUserRepository playgroundUserRepository) {
        this.notificationRepository = notificationRepository;
        this.notificationEventPublisher = notificationEventPublisher;
        this.playgroundUserRepository = playgroundUserRepository;
    }

    @ApplicationModuleListener
    public void onCreateNotification(CreateNotificationApplicationEvent event) {
        Set<UUID> causeIds = event.requests().stream()
                .map(CreateNotificationRequest::causeId)
                .collect(Collectors.toSet());
        Set<Identity> written = notificationRepository.findByCauseIdIn(causeIds).stream()
                .map(Identity::of)
                .collect(Collectors.toSet());
        List<Notification> notifications = event.requests().stream()
                .filter(request -> written.add(Identity.of(request)))
                .map(this::convert)
                .toList();
        for (Notification notification : notificationRepository.saveAll(notifications)) {
            notificationEventPublisher.publishAfterCommit(
                    new NotificationEvent(notification.getUser().getId(), notification.getId()));
        }
    }

    private Notification convert(CreateNotificationRequest request) {
        Notification notification = new Notification();
        notification.setCauseId(request.causeId());
        notification.setTemplate(request.template());
        notification.setTokenMap(request.tokenMap());
        notification.setUser(playgroundUserRepository.getReferenceById(request.recipientId()));
        notification.setRead(false);
        return notification;
    }

    private record Identity(UUID causeId, Long recipientId, NotificationTemplate template) {

        static Identity of(CreateNotificationRequest request) {
            return new Identity(request.causeId(), request.recipientId(), request.template());
        }

        static Identity of(Notification notification) {
            return new Identity(
                    notification.getCauseId(), notification.getUser().getId(), notification.getTemplate());
        }
    }
}
