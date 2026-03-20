package com.wilton.playground.notification.service.impl;

import com.wilton.playground.notification.domain.Notification;
import com.wilton.playground.notification.repository.NotificationRepository;
import com.wilton.playground.notification.service.NotificationEventPublisher;
import com.wilton.playground.notification.service.dto.CreateNotificationRequest;
import com.wilton.playground.notification.service.dto.event.NotificationEvent;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Component
public class NotificationEventListener {
    private final NotificationRepository notificationRepository;
    private final NotificationEventPublisher notificationEventPublisher;
    private final PlaygroundUserRepository playgroundUserRepository;

    @Autowired
    public NotificationEventListener(
            NotificationRepository notificationRepository,
            NotificationEventPublisher notificationEventPublisher,
            PlaygroundUserRepository playgroundUserRepository) {
        this.notificationRepository = notificationRepository;
        this.notificationEventPublisher = notificationEventPublisher;
        this.playgroundUserRepository = playgroundUserRepository;
    }

    @ApplicationModuleListener
    void onCreateNotification(CreateNotificationApplicationEvent event) {
        List<Notification> notifications =
                event.requests().stream().map(this::convert).toList();
        notifications = notificationRepository.saveAll(notifications);
        for (Notification notification : notifications) {
            NotificationEvent notifEvent = new NotificationEvent();
            notifEvent.setUserId(notification.getUser().getId());
            notifEvent.setNotificationId(notification.getId());
            broadcastNotificationEvent(notifEvent);
        }
    }

    private void broadcastNotificationEvent(NotificationEvent event) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                notificationEventPublisher.publish(event);
            }
        });
    }

    private Notification convert(CreateNotificationRequest request) {
        Notification notification = new Notification();
        notification.setTemplate(request.getTemplate());
        notification.setTokenMap(request.getTokenMap());
        notification.setUser(playgroundUserRepository.getReferenceById(request.getRecipientId()));
        notification.setRead(false);
        return notification;
    }
}
