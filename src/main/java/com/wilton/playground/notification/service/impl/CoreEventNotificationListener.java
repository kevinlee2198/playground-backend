package com.wilton.playground.notification.service.impl;

import com.wilton.playground.core.service.dto.event.AddedToGameNotificationEvent;
import com.wilton.playground.core.service.dto.event.GameInvitationNotificationEvent;
import com.wilton.playground.core.service.dto.event.GameStartedNotificationEvent;
import com.wilton.playground.notification.domain.NotificationTemplate;
import com.wilton.playground.notification.service.NotificationPublisher;
import com.wilton.playground.notification.service.dto.CreateNotificationRequest;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

@Component
public class CoreEventNotificationListener {

    private static final Logger log = LoggerFactory.getLogger(CoreEventNotificationListener.class);

    private final NotificationPublisher notificationPublisher;

    @Autowired
    public CoreEventNotificationListener(NotificationPublisher notificationPublisher) {
        this.notificationPublisher = notificationPublisher;
    }

    @ApplicationModuleListener
    public void onGameInvitationNotification(GameInvitationNotificationEvent event) {
        log.debug(
                "Processing game invitation notification for recipient {} game {}",
                event.recipientId(),
                event.gameId());
        notificationPublisher.publish(CreateNotificationRequest.builder()
                .recipientId(event.recipientId())
                .template(NotificationTemplate.GAME_INVITATION_RECEIVED)
                .tokenMap(event.toTokenMap())
                .build());
    }

    @ApplicationModuleListener
    public void onGameStartedNotification(GameStartedNotificationEvent event) {
        log.debug(
                "Processing game started notifications for game {} with {} recipients",
                event.gameId(),
                event.recipientIds().size());
        List<CreateNotificationRequest> requests = event.recipientIds().stream()
                .map(recipientId -> CreateNotificationRequest.builder()
                        .recipientId(recipientId)
                        .template(NotificationTemplate.GAME_STARTED)
                        .tokenMap(Map.of("gameId", event.gameId()))
                        .build())
                .toList();
        notificationPublisher.publish(requests);
    }

    @ApplicationModuleListener
    public void onAddedToGameNotification(AddedToGameNotificationEvent event) {
        Map<String, Object> tokenMap = Map.of("gameId", event.gameId(), "actorId", event.actorId());
        notificationPublisher.publish(event.recipientIds().stream()
                .map(recipientId -> CreateNotificationRequest.builder()
                        .recipientId(recipientId)
                        .template(NotificationTemplate.ADDED_TO_GAME)
                        .tokenMap(tokenMap)
                        .build())
                .toList());
    }
}
