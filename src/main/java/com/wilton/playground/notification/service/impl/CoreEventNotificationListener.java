package com.wilton.playground.notification.service.impl;

import com.wilton.playground.core.service.GameAthleteUserIdResolver;
import com.wilton.playground.core.service.PeopleOfGames;
import com.wilton.playground.core.service.dto.event.AddedToGameNotificationEvent;
import com.wilton.playground.core.service.dto.event.GameCancelledEvent;
import com.wilton.playground.core.service.dto.event.GameInvitationNotificationEvent;
import com.wilton.playground.core.service.dto.event.GameMovedEvent;
import com.wilton.playground.core.service.dto.event.GameResumedEvent;
import com.wilton.playground.core.service.dto.event.GameStartedEvent;
import com.wilton.playground.core.service.dto.event.GamesChangedEvent;
import com.wilton.playground.notification.domain.NotificationTemplate;
import com.wilton.playground.notification.service.NotificationPublisher;
import com.wilton.playground.notification.service.dto.CreateNotificationRequest;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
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

    private final GameAthleteUserIdResolver athletes;
    private final PeopleOfGames peopleOfGames;
    private final NotificationPublisher notificationPublisher;

    @Autowired
    CoreEventNotificationListener(
            GameAthleteUserIdResolver athletes,
            PeopleOfGames peopleOfGames,
            NotificationPublisher notificationPublisher) {
        this.athletes = athletes;
        this.peopleOfGames = peopleOfGames;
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
                event.eventId(),
                NotificationTemplate.GAME_STARTED,
                athletes.resolveAthleteUserIds(event.gameId()),
                Map.of("gameId", event.gameId()));
    }

    @ApplicationModuleListener
    public void onGameMoved(GameMovedEvent event) {
        Map<String, Object> tokens = new HashMap<>();
        tokens.put("gameId", event.gameId());
        Set<Long> withAnotherStart = Set.of();
        if (event.previousStart() != null) {
            tokens.put("previousStartDate", event.previousStart().toString());
            withAnotherStart = Set.of(event.gameId());
        }
        tell(
                event.eventId(),
                NotificationTemplate.GAME_RESCHEDULED,
                gameIdsByRecipient(event.actorId(), Set.of(event.gameId()), withAnotherStart)
                        .keySet(),
                tokens);
    }

    @ApplicationModuleListener
    public void onGameCancelled(GameCancelledEvent event) {
        tell(
                event.eventId(),
                NotificationTemplate.GAME_CANCELLED,
                gameIdsByRecipient(event.actorId(), Set.of(event.gameId()), Set.of())
                        .keySet(),
                Map.of("gameId", event.gameId()));
    }

    @ApplicationModuleListener
    public void onGameResumed(GameResumedEvent event) {
        tell(
                event.eventId(),
                NotificationTemplate.GAME_RESUMED,
                gameIdsByRecipient(event.actorId(), Set.of(event.gameId()), Set.of())
                        .keySet(),
                Map.of("gameId", event.gameId()));
    }

    @ApplicationModuleListener
    public void onGamesChanged(GamesChangedEvent event) {
        List<CreateNotificationRequest> requests =
                gameIdsByRecipient(event.actorId(), event.gameIds(), event.gameIdsWithAnotherStart())
                        .entrySet()
                        .stream()
                        .map(recipient -> new CreateNotificationRequest(
                                event.eventId(),
                                NotificationTemplate.GAMES_CHANGED,
                                recipient.getKey(),
                                Map.of("groupId", event.groupId(), "gameIds", recipient.getValue())))
                        .toList();
        log.debug(
                "Telling {} people of {} changed games of group {}",
                requests.size(),
                event.gameIds().size(),
                event.groupId());
        if (!requests.isEmpty()) {
            notificationPublisher.publish(requests);
        }
    }

    @ApplicationModuleListener
    public void onAddedToGameNotification(AddedToGameNotificationEvent event) {
        tell(
                event.eventId(),
                NotificationTemplate.ADDED_TO_GAME,
                event.recipientIds(),
                Map.of("gameId", event.gameId(), "actorId", event.actorId()));
    }

    private Map<Long, List<Long>> gameIdsByRecipient(
            Long actorId, Set<Long> gameIds, Set<Long> gameIdsWithAnotherStart) {
        Map<Long, List<Long>> gameIdsByRecipient =
                new HashMap<>(peopleOfGames.gameIdsByAccount(gameIds, gameIdsWithAnotherStart));
        gameIdsByRecipient.remove(actorId);
        return gameIdsByRecipient;
    }

    private void tell(
            UUID causeId, NotificationTemplate template, Collection<Long> recipientIds, Map<String, Object> tokens) {
        log.debug("Telling {} of game {} to {} recipients", template, tokens.get("gameId"), recipientIds.size());
        if (recipientIds.isEmpty()) {
            return;
        }
        notificationPublisher.publish(CreateNotificationRequest.forRecipients(causeId, template, recipientIds, tokens));
    }
}
