package com.wilton.playground.notification.service.impl;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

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
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class CoreEventNotificationListenerTest {

    private CoreEventNotificationListener listener;

    @Mock
    private GameAthleteUserIdResolver athletes;

    @Mock
    private PeopleOfGames peopleOfGames;

    @Mock
    private NotificationPublisher notificationPublisher;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        listener = new CoreEventNotificationListener(athletes, peopleOfGames, notificationPublisher);
    }

    @Nested
    class OnGameInvitationNotification {

        @Test
        void publishesNotificationWithCorrectTemplateAndTokens() {
            var event = new GameInvitationNotificationEvent(1L, 10L, 2L, 42L);

            listener.onGameInvitationNotification(event);

            verify(notificationPublisher)
                    .publish(new CreateNotificationRequest(
                            event.eventId(),
                            NotificationTemplate.GAME_INVITATION_RECEIVED,
                            1L,
                            Map.of("gameId", 10L, "inviterId", 2L, "invitationId", 42L)));
        }
    }

    @Nested
    class OnGameStarted {

        @Test
        void tellsThePlayers() {
            when(athletes.resolveAthleteUserIds(5L)).thenReturn(Set.of(2L));
            var event = new GameStartedEvent(5L);

            listener.onGameStarted(event);

            verify(notificationPublisher)
                    .publish(List.of(new CreateNotificationRequest(
                            event.eventId(), NotificationTemplate.GAME_STARTED, 2L, Map.of("gameId", 5L))));
        }
    }

    @Nested
    class OnGameCancelled {

        @Test
        void tellsItsPeopleButTheCanceller() {
            when(peopleOfGames.gameIdsByAccount(Set.of(5L), Set.of()))
                    .thenReturn(Map.of(2L, List.of(5L), 9L, List.of(5L)));
            var event = new GameCancelledEvent(5L, 9L);

            listener.onGameCancelled(event);

            verify(notificationPublisher)
                    .publish(List.of(new CreateNotificationRequest(
                            event.eventId(), NotificationTemplate.GAME_CANCELLED, 2L, Map.of("gameId", 5L))));
        }
    }

    @Nested
    class OnGameResumed {

        @Test
        void tellsItsPeopleButWhoResumedIt() {
            when(peopleOfGames.gameIdsByAccount(Set.of(5L), Set.of()))
                    .thenReturn(Map.of(2L, List.of(5L), 9L, List.of(5L)));
            var event = new GameResumedEvent(5L, 9L);

            listener.onGameResumed(event);

            verify(notificationPublisher)
                    .publish(List.of(new CreateNotificationRequest(
                            event.eventId(), NotificationTemplate.GAME_RESUMED, 2L, Map.of("gameId", 5L))));
        }
    }

    @Nested
    class OnGamesChanged {

        @Test
        void tellsEachPersonOnceOfTheirGames_butNotWhoDidIt() {
            when(peopleOfGames.gameIdsByAccount(Set.of(5L, 6L), Set.of(6L)))
                    .thenReturn(Map.of(2L, List.of(5L, 6L), 9L, List.of(5L)));
            var event = new GamesChangedEvent(7L, 9L, Set.of(5L, 6L), Set.of(6L));

            listener.onGamesChanged(event);

            verify(notificationPublisher)
                    .publish(List.of(new CreateNotificationRequest(
                            event.eventId(),
                            NotificationTemplate.GAMES_CHANGED,
                            2L,
                            Map.of("groupId", 7L, "gameIds", List.of(5L, 6L)))));
        }

        @Test
        void withoutAnotherPerson_tellsNobody() {
            when(peopleOfGames.gameIdsByAccount(Set.of(5L), Set.of())).thenReturn(Map.of(9L, List.of(5L)));

            listener.onGamesChanged(new GamesChangedEvent(7L, 9L, Set.of(5L), Set.of()));

            verifyNoInteractions(notificationPublisher);
        }
    }

    @Nested
    class OnGameMoved {

        @Test
        void tellsItsPeopleButTheMover_andNamesThePreviousStart() {
            when(peopleOfGames.gameIdsByAccount(Set.of(5L), Set.of(5L)))
                    .thenReturn(Map.of(2L, List.of(5L), 9L, List.of(5L)));
            var event = new GameMovedEvent(5L, 9L, Instant.parse("2026-05-01T18:00:00Z"), true);

            listener.onGameMoved(event);

            verify(notificationPublisher)
                    .publish(List.of(new CreateNotificationRequest(
                            event.eventId(),
                            NotificationTemplate.GAME_RESCHEDULED,
                            2L,
                            Map.of("gameId", 5L, "previousStartDate", "2026-05-01T18:00:00Z"))));
        }

        @Test
        void withoutAnotherPlayer_orOnceTheGameIsGone_tellsNobody() {
            when(peopleOfGames.gameIdsByAccount(Set.of(5L), Set.of())).thenReturn(Map.of(9L, List.of(5L)));
            when(peopleOfGames.gameIdsByAccount(Set.of(6L), Set.of())).thenReturn(Map.of());

            listener.onGameMoved(new GameMovedEvent(5L, 9L, null, false));
            listener.onGameMoved(new GameMovedEvent(6L, 9L, null, false));

            verifyNoInteractions(notificationPublisher);
        }
    }

    @Nested
    class OnAddedToGameNotification {

        @Test
        void onAddedToGameNotification_oneRequestPerRecipient_tokenMapGameAndActor() {
            var event = new AddedToGameNotificationEvent(5L, 9L, List.of(1L, 2L));

            listener.onAddedToGameNotification(event);

            Map<String, Object> tokens = Map.of("gameId", 5L, "actorId", 9L);
            verify(notificationPublisher)
                    .publish(List.of(
                            new CreateNotificationRequest(
                                    event.eventId(), NotificationTemplate.ADDED_TO_GAME, 1L, tokens),
                            new CreateNotificationRequest(
                                    event.eventId(), NotificationTemplate.ADDED_TO_GAME, 2L, tokens)));
        }
    }
}
