package com.wilton.playground.notification.service.impl;

import com.wilton.playground.core.service.GameAthleteUserIdResolver;
import com.wilton.playground.core.service.PeopleOfGames;
import com.wilton.playground.core.service.dto.event.AddedToGameNotificationEvent;
import com.wilton.playground.core.service.dto.event.AnswersChangedEvent;
import com.wilton.playground.core.service.dto.event.AthleteCannotComeEvent;
import com.wilton.playground.core.service.dto.event.GameCancelledEvent;
import com.wilton.playground.core.service.dto.event.GameInvitationNotificationEvent;
import com.wilton.playground.core.service.dto.event.GameMovedEvent;
import com.wilton.playground.core.service.dto.event.GameReminderDueEvent;
import com.wilton.playground.core.service.dto.event.GameResumedEvent;
import com.wilton.playground.core.service.dto.event.GameStartedEvent;
import com.wilton.playground.core.service.dto.event.GamesChangedEvent;
import com.wilton.playground.core.service.dto.event.PlaceFreeEvent;
import com.wilton.playground.notification.domain.NotificationTemplate;
import com.wilton.playground.notification.service.NotificationPublisher;
import com.wilton.playground.notification.service.dto.CreateNotificationRequest;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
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
    public void onGameReminderDue(GameReminderDueEvent event) {
        Map<String, Object> tokens = Map.of("gameId", event.gameId());
        switch (event.kind()) {
            case QUESTION ->
                tell(
                        event.eventId(),
                        NotificationTemplate.GAME_QUESTION,
                        peopleOfGames.accountsWithoutAnAnswer(event.gameId()),
                        tokens);
            case DAY_BEFORE ->
                tell(
                        event.eventId(),
                        NotificationTemplate.GAME_REMINDER,
                        athletes.resolveAthleteUserIds(event.gameId()),
                        tokens);
        }
    }

    @ApplicationModuleListener
    public void onGameMoved(GameMovedEvent event) {
        Map<String, Object> tokens = new HashMap<>();
        tokens.put("gameId", event.gameId());
        boolean hasAnotherStart = event.previousStart() != null;
        if (hasAnotherStart) {
            tokens.put("previousStartDate", event.previousStart().toString());
        }
        tell(
                event.eventId(),
                NotificationTemplate.GAME_RESCHEDULED,
                recipientsOf(event.gameId(), hasAnotherStart, event.actorId()),
                tokens);
    }

    @ApplicationModuleListener
    public void onGameCancelled(GameCancelledEvent event) {
        tell(
                event.eventId(),
                NotificationTemplate.GAME_CANCELLED,
                recipientsOf(event.gameId(), false, event.actorId()),
                Map.of("gameId", event.gameId()));
    }

    @ApplicationModuleListener
    public void onGameResumed(GameResumedEvent event) {
        tell(
                event.eventId(),
                NotificationTemplate.GAME_RESUMED,
                recipientsOf(event.gameId(), false, event.actorId()),
                Map.of("gameId", event.gameId()));
    }

    @ApplicationModuleListener
    public void onGamesChanged(GamesChangedEvent event) {
        List<CreateNotificationRequest> requests =
                gameIdsByRecipient(event.gameIds(), event.gameIdsWithAnotherStart(), event.actorId())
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
    public void onAnswersChanged(AnswersChangedEvent event) {
        List<CreateNotificationRequest> requests =
                peopleOfGames.withGamesTheyMaySee(event.gameIdsByAccount()).entrySet().stream()
                        .map(recipient -> new CreateNotificationRequest(
                                event.eventId(),
                                NotificationTemplate.YOUR_ANSWER_CHANGED,
                                recipient.getKey(),
                                answerTokens(event, recipient.getValue())))
                        .toList();
        log.debug("Telling {} people of their changed answer", requests.size());
        if (!requests.isEmpty()) {
            notificationPublisher.publish(requests);
        }
    }

    private static Map<String, Object> answerTokens(AnswersChangedEvent event, List<Long> gameIds) {
        Map<String, Object> tokens = new HashMap<>();
        tokens.put("gameIds", gameIds);
        tokens.put("answer", event.answer().name());
        if (event.changedById() != null) {
            tokens.put("changedById", event.changedById());
        }
        return tokens;
    }

    @ApplicationModuleListener
    public void onPlaceFree(PlaceFreeEvent event) {
        Set<Long> waiting = new HashSet<>(peopleOfGames.accountsWaiting(event.gameId()));
        waiting.remove(event.actorId());
        tell(event.eventId(), NotificationTemplate.PLACE_FREE, waiting, Map.of("gameId", event.gameId()));
    }

    @ApplicationModuleListener
    public void onAthleteCannotCome(AthleteCannotComeEvent event) {
        Long gameId = event.gameId();
        Set<Long> recipients = new HashSet<>();
        if (event.late()) {
            recipients.addAll(peopleOfGames.accountsToTellOfALateDropOut(gameId, event.userId()));
        }
        if (event.inviterId() != null) {
            recipients.addAll(peopleOfGames
                    .withGamesTheyMaySee(Map.of(event.inviterId(), List.of(gameId)))
                    .keySet());
        }
        recipients.remove(event.userId());
        tell(
                event.eventId(),
                NotificationTemplate.ATHLETE_CANNOT_COME,
                recipients,
                Map.of("gameId", gameId, "userId", event.userId()));
    }

    @ApplicationModuleListener
    public void onAddedToGameNotification(AddedToGameNotificationEvent event) {
        tell(
                event.eventId(),
                NotificationTemplate.ADDED_TO_GAME,
                event.recipientIds(),
                Map.of("gameId", event.gameId(), "actorId", event.actorId()));
    }

    private Set<Long> recipientsOf(Long gameId, boolean hasAnotherStart, Long actorId) {
        Set<Long> gameIds = Set.of(gameId);
        return gameIdsByRecipient(gameIds, hasAnotherStart ? gameIds : Set.of(), actorId)
                .keySet();
    }

    private Map<Long, List<Long>> gameIdsByRecipient(
            Set<Long> gameIds, Set<Long> gameIdsWithAnotherStart, Long actorId) {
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
