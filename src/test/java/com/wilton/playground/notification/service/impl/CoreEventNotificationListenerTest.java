package com.wilton.playground.notification.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.verify;

import com.wilton.playground.core.service.dto.event.AddedToGameNotificationEvent;
import com.wilton.playground.core.service.dto.event.GameInvitationNotificationEvent;
import com.wilton.playground.core.service.dto.event.GameStartedNotificationEvent;
import com.wilton.playground.notification.domain.NotificationTemplate;
import com.wilton.playground.notification.service.NotificationPublisher;
import com.wilton.playground.notification.service.dto.CreateNotificationRequest;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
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
                    .publish(argThat((CreateNotificationRequest req) ->
                            req.getRecipientId().equals(1L)
                                    && req.getTemplate() == NotificationTemplate.GAME_INVITATION_RECEIVED
                                    && req.getTokenMap().get("gameId").equals(10L)
                                    && req.getTokenMap().get("inviterId").equals(2L)
                                    && req.getTokenMap().get("invitationId").equals(42L)));
        }
    }

    @Nested
    class OnGameStartedNotification {

        @Test
        void publishesNotificationForEachRecipient() {
            var event = new GameStartedNotificationEvent(5L, List.of(1L, 2L, 3L));

            listener.onGameStartedNotification(event);

            verify(notificationPublisher)
                    .publish(argThat((List<CreateNotificationRequest> requests) -> requests.size() == 3
                            && requests.stream()
                                    .allMatch(r -> r.getTemplate() == NotificationTemplate.GAME_STARTED
                                            && r.getTokenMap().get("gameId").equals(5L))
                            && requests.stream()
                                    .map(CreateNotificationRequest::getRecipientId)
                                    .toList()
                                    .containsAll(List.of(1L, 2L, 3L))));
        }
    }

    @Nested
    class OnAddedToGameNotification {

        @Test
        void onAddedToGameNotification_oneRequestPerRecipient_tokenMapGameAndActor() {
            listener.onAddedToGameNotification(new AddedToGameNotificationEvent(5L, 9L, List.of(1L, 2L)));

            ArgumentCaptor<List<CreateNotificationRequest>> sent = ArgumentCaptor.captor();
            verify(notificationPublisher).publish(sent.capture());
            assertThat(sent.getValue())
                    .extracting(
                            CreateNotificationRequest::getRecipientId,
                            CreateNotificationRequest::getTemplate,
                            CreateNotificationRequest::getTokenMap)
                    .containsExactly(
                            tuple(1L, NotificationTemplate.ADDED_TO_GAME, Map.of("gameId", 5L, "actorId", 9L)),
                            tuple(2L, NotificationTemplate.ADDED_TO_GAME, Map.of("gameId", 5L, "actorId", 9L)));
        }
    }
}
