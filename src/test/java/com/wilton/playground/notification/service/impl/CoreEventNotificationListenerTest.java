package com.wilton.playground.notification.service.impl;

import static org.mockito.Mockito.verify;

import com.wilton.playground.core.service.dto.event.AddedToGameNotificationEvent;
import com.wilton.playground.core.service.dto.event.GameInvitationNotificationEvent;
import com.wilton.playground.core.service.dto.event.GameStartedNotificationEvent;
import com.wilton.playground.notification.domain.NotificationTemplate;
import com.wilton.playground.notification.service.NotificationPublisher;
import com.wilton.playground.notification.service.dto.CreateNotificationRequest;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class CoreEventNotificationListenerTest {

    private CoreEventNotificationListener listener;

    @Mock
    private NotificationPublisher notificationPublisher;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        listener = new CoreEventNotificationListener(notificationPublisher);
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
    class OnGameStartedNotification {

        @Test
        void publishesNotificationForEachRecipient() {
            var event = new GameStartedNotificationEvent(UUID.randomUUID(), 5L, List.of(1L, 2L));

            listener.onGameStartedNotification(event);

            Map<String, Object> tokens = Map.of("gameId", 5L);
            verify(notificationPublisher)
                    .publish(List.of(
                            new CreateNotificationRequest(
                                    event.eventId(), NotificationTemplate.GAME_STARTED, 1L, tokens),
                            new CreateNotificationRequest(
                                    event.eventId(), NotificationTemplate.GAME_STARTED, 2L, tokens)));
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
