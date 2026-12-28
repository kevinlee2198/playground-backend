package com.wilton.playground.notification.service.impl;

import static org.mockito.Mockito.verify;

import com.wilton.playground.notification.domain.NotificationTemplate;
import com.wilton.playground.notification.service.dto.CreateNotificationRequest;
import com.wilton.playground.notification.service.impl.dto.CreateNotificationApplicationEvent;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.context.ApplicationEventPublisher;

class NotificationPublisherImplTest {

    private NotificationPublisherImpl publisher;

    @Mock
    private ApplicationEventPublisher applicationEventPublisher;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        publisher = new NotificationPublisherImpl(applicationEventPublisher);
    }

    @Nested
    class PublishSingle {
        @Test
        void publishesSingleRequestAsEvent() {
            CreateNotificationRequest request = gameStartedFor(1L);

            publisher.publish(request);

            verify(applicationEventPublisher).publishEvent(new CreateNotificationApplicationEvent(List.of(request)));
        }
    }

    @Nested
    class PublishBatch {
        @Test
        void publishesBatchRequestsAsEvent() {
            List<CreateNotificationRequest> requests = List.of(gameStartedFor(1L), gameStartedFor(2L));

            publisher.publish(requests);

            verify(applicationEventPublisher).publishEvent(new CreateNotificationApplicationEvent(requests));
        }
    }

    private static CreateNotificationRequest gameStartedFor(Long recipientId) {
        return new CreateNotificationRequest(
                UUID.randomUUID(), NotificationTemplate.GAME_STARTED, recipientId, Map.of("gameId", 42L));
    }
}
