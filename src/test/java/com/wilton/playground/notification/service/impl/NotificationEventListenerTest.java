package com.wilton.playground.notification.service.impl;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.notification.NotificationTemplate;
import com.wilton.playground.notification.domain.Notification;
import com.wilton.playground.notification.repository.NotificationRepository;
import com.wilton.playground.notification.service.NotificationEventPublisher;
import com.wilton.playground.notification.service.dto.CreateNotificationRequest;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class NotificationEventListenerTest {

    private NotificationEventListener listener;

    @Mock
    private NotificationRepository notificationRepository;

    @Mock
    private NotificationEventPublisher notificationEventPublisher;

    @Mock
    private PlaygroundUserRepository playgroundUserRepository;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        listener = new NotificationEventListener(
                notificationRepository, notificationEventPublisher, playgroundUserRepository);
        TransactionSynchronizationManager.initSynchronization();
    }

    @AfterEach
    void tearDown() {
        TransactionSynchronizationManager.clearSynchronization();
    }

    @Nested
    class OnCreateNotification {

        @Test
        void persistsNotificationFromEvent() {
            PlaygroundUser user = new PlaygroundUser();
            user.setId("user-1");
            when(playgroundUserRepository.getReferenceById("user-1")).thenReturn(user);

            Notification saved = new Notification();
            saved.setId(100L);
            saved.setUser(user);
            when(notificationRepository.saveAll(any())).thenReturn(List.of(saved));

            CreateNotificationRequest request = CreateNotificationRequest.builder()
                    .template(NotificationTemplate.GAME_STARTED)
                    .recipientId("user-1")
                    .tokenMap(Map.of("gameId", 42L))
                    .build();
            CreateNotificationApplicationEvent event = new CreateNotificationApplicationEvent(List.of(request));

            listener.onCreateNotification(event);

            verify(notificationRepository).saveAll(argThat(notifications -> {
                List<Notification> list = (List<Notification>) notifications;
                return list.size() == 1
                        && list.get(0).getTemplate() == NotificationTemplate.GAME_STARTED
                        && !list.get(0).isRead();
            }));
        }

        @Test
        void persistsMultipleNotificationsFromBatchEvent() {
            PlaygroundUser user1 = new PlaygroundUser();
            user1.setId("user-1");
            PlaygroundUser user2 = new PlaygroundUser();
            user2.setId("user-2");
            when(playgroundUserRepository.getReferenceById("user-1")).thenReturn(user1);
            when(playgroundUserRepository.getReferenceById("user-2")).thenReturn(user2);

            Notification saved1 = new Notification();
            saved1.setId(100L);
            saved1.setUser(user1);
            Notification saved2 = new Notification();
            saved2.setId(101L);
            saved2.setUser(user2);
            when(notificationRepository.saveAll(any())).thenReturn(List.of(saved1, saved2));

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
            CreateNotificationApplicationEvent event = new CreateNotificationApplicationEvent(requests);

            listener.onCreateNotification(event);

            verify(notificationRepository).saveAll(argThat(notifications -> ((List<?>) notifications).size() == 2));
        }
    }
}
