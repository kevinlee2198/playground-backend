package com.wilton.playground.notification.service.impl;

import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.verify;

import com.wilton.playground.core.service.dto.event.GameInvitationNotificationEvent;
import com.wilton.playground.core.service.dto.event.GameStartedNotificationEvent;
import com.wilton.playground.notification.domain.NotificationTemplate;
import com.wilton.playground.notification.service.NotificationPublisher;
import com.wilton.playground.notification.service.dto.CreateNotificationRequest;
import java.util.List;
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
}
