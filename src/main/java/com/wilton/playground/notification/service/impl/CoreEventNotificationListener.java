package com.wilton.playground.notification.service.impl;

import com.wilton.playground.core.service.GameParticipantUserIdResolver;
import com.wilton.playground.core.service.dto.event.AddedToGameNotificationEvent;
import com.wilton.playground.core.service.dto.event.GameInvitationNotificationEvent;
import com.wilton.playground.core.service.dto.event.GameMovedEvent;
import com.wilton.playground.core.service.dto.event.GameStartedNotificationEvent;
import com.wilton.playground.notification.domain.NotificationTemplate;
import com.wilton.playground.notification.service.NotificationPublisher;
import com.wilton.playground.notification.service.dto.CreateNotificationRequest;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

@Component
class CoreEventNotificationListener {

    private static final Logger log = LoggerFactory.getLogger(CoreEventNotificationListener.class);

    private final GameParticipantUserIdResolver participants;
    private final NotificationPublisher notificationPublisher;

    @Autowired
    CoreEventNotificationListener(
            GameParticipantUserIdResolver participants, NotificationPublisher notificationPublisher) {
        this.participants = participants;
        this.notificationPublisher = notificationPublisher;
    }

    @ApplicationModuleListener
    public void onGameInvitationNotification(GameInvitationNotificationEvent event) {
        log.debug(
                "Processing game invitation notification for recipient {} game {}",
                event.recipientId(),
                event.gameId());
        notificationPublisher.publish(new CreateNotificationRequest(
                event.eventId(),
                NotificationTemplate.GAME_INVITATION_RECEIVED,
                event.recipientId(),
                event.toTokenMap()));
    }

    @ApplicationModuleListener
    public void onGameStartedNotification(GameStartedNotificationEvent event) {
        log.debug(
                "Processing game started notifications for game {} with {} recipients",
                event.gameId(),
                event.recipientIds().size());
        notificationPublisher.publish(CreateNotificationRequest.forRecipients(
                event.eventId(),
                NotificationTemplate.GAME_STARTED,
                event.recipientIds(),
                Map.of("gameId", event.gameId())));
    }

    @ApplicationModuleListener
    public void onGameMoved(GameMovedEvent event) {
        Set<Long> recipientIds = new HashSet<>(participants.resolveParticipantUserIds(event.gameId()));
        recipientIds.remove(event.actorId());
        log.debug("Processing moved game {} with {} recipients", event.gameId(), recipientIds.size());
        if (recipientIds.isEmpty()) {
            return;
        }
        Map<String, Object> tokens = new HashMap<>();
        tokens.put("gameId", event.gameId());
        if (event.previousStart() != null) {
            tokens.put("previousStartDate", event.previousStart().toString());
        }
        notificationPublisher.publish(CreateNotificationRequest.forRecipients(
                event.eventId(), NotificationTemplate.GAME_RESCHEDULED, recipientIds, tokens));
    }

    @ApplicationModuleListener
    public void onAddedToGameNotification(AddedToGameNotificationEvent event) {
        notificationPublisher.publish(CreateNotificationRequest.forRecipients(
                event.eventId(),
                NotificationTemplate.ADDED_TO_GAME,
                event.recipientIds(),
                Map.of("gameId", event.gameId(), "actorId", event.actorId())));
    }
}
