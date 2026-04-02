package com.wilton.playground.notification.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;

import com.wilton.playground.common.notification.NotificationTemplate;
import com.wilton.playground.notification.service.dto.CreateNotificationRequest;
import com.wilton.playground.notification.service.impl.dto.CreateNotificationApplicationEvent;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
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
            CreateNotificationRequest request = CreateNotificationRequest.builder()
                    .template(NotificationTemplate.GAME_STARTED)
                    .recipientId("user-1")
                    .tokenMap(Map.of("gameId", 42L))
                    .build();

            publisher.publish(request);

            ArgumentCaptor<CreateNotificationApplicationEvent> captor =
                    ArgumentCaptor.forClass(CreateNotificationApplicationEvent.class);
            verify(applicationEventPublisher).publishEvent(captor.capture());
            CreateNotificationApplicationEvent event = captor.getValue();
            assertThat(event.requests()).hasSize(1);
            assertThat(event.requests().get(0).getRecipientId()).isEqualTo("user-1");
        }
    }

    @Nested
    class PublishBatch {
        @Test
        void publishesBatchRequestsAsEvent() {
            List<CreateNotificationRequest> requests = List.of(
                    CreateNotificationRequest.builder()
                            .template(NotificationTemplate.GAME_STARTED)
                            .recipientId("user-1")
                            .tokenMap(Map.of("gameId", 1L))
                            .build(),
                    CreateNotificationRequest.builder()
                            .template(NotificationTemplate.GAME_STARTED)
                            .recipientId("user-2")
                            .tokenMap(Map.of("gameId", 1L))
                            .build());

            publisher.publish(requests);

            ArgumentCaptor<CreateNotificationApplicationEvent> captor =
                    ArgumentCaptor.forClass(CreateNotificationApplicationEvent.class);
            verify(applicationEventPublisher).publishEvent(captor.capture());
            assertThat(captor.getValue().requests()).hasSize(2);
        }
    }
}
