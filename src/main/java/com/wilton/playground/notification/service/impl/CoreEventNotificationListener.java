package com.wilton.playground.notification.service.impl;

import com.wilton.playground.core.service.GameParticipantUserIdResolver;
import com.wilton.playground.core.service.dto.event.AddedToGameNotificationEvent;
import com.wilton.playground.core.service.dto.event.GameCancelledEvent;
import com.wilton.playground.core.service.dto.event.GameInvitationNotificationEvent;
import com.wilton.playground.core.service.dto.event.GameMovedEvent;
import com.wilton.playground.core.service.dto.event.GameStartedEvent;
import com.wilton.playground.notification.domain.NotificationTemplate;
import com.wilton.playground.notification.service.NotificationPublisher;
import com.wilton.playground.notification.service.dto.CreateNotificationRequest;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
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
    public void onGameStarted(GameStartedEvent event) {
        tell(
                participants.resolveParticipantUserIds(event.gameId()),
                event.eventId(),
                NotificationTemplate.GAME_STARTED,
                Map.of("gameId", event.gameId()));
    }

    @ApplicationModuleListener
    public void onGameMoved(GameMovedEvent event) {
        Map<String, Object> tokens = new HashMap<>();
        tokens.put("gameId", event.gameId());
        if (event.previousStart() != null) {
            tokens.put("previousStartDate", event.previousStart().toString());
        }
        tell(
                participantsExcept(event.actorId(), event.gameId()),
                event.eventId(),
                NotificationTemplate.GAME_RESCHEDULED,
                tokens);
    }

    @ApplicationModuleListener
    public void onGameCancelled(GameCancelledEvent event) {
        tell(
                participantsExcept(event.actorId(), event.gameId()),
                event.eventId(),
                NotificationTemplate.GAME_CANCELLED,
                Map.of("gameId", event.gameId()));
    }

    @ApplicationModuleListener
    public void onAddedToGameNotification(AddedToGameNotificationEvent event) {
        notificationPublisher.publish(CreateNotificationRequest.forRecipients(
                event.eventId(),
                NotificationTemplate.ADDED_TO_GAME,
                event.recipientIds(),
                Map.of("gameId", event.gameId(), "actorId", event.actorId())));
    }

    private Set<Long> participantsExcept(Long actorId, Long gameId) {
        Set<Long> others = new HashSet<>(participants.resolveParticipantUserIds(gameId));
        others.remove(actorId);
        return others;
    }

    private void tell(Set<Long> recipientIds, UUID causeId, NotificationTemplate template, Map<String, Object> tokens) {
        log.debug("Telling {} of game {} to {} recipients", template, tokens.get("gameId"), recipientIds.size());
        if (recipientIds.isEmpty()) {
            return;
        }
        notificationPublisher.publish(CreateNotificationRequest.forRecipients(causeId, template, recipientIds, tokens));
    }
}
