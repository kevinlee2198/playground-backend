package com.wilton.playground.notification.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.notification.domain.Notification;
import com.wilton.playground.notification.domain.NotificationTemplate;
import com.wilton.playground.notification.repository.NotificationRepository;
import com.wilton.playground.notification.service.NotificationEventPublisher;
import com.wilton.playground.notification.service.dto.event.NotificationEvent;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;

class NotificationServiceImplTest {

    private NotificationServiceImpl service;

    @Mock
    private NotificationRepository notificationRepository;

    @Mock
    private NotificationEventPublisher notificationEventPublisher;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new NotificationServiceImpl(notificationRepository, notificationEventPublisher);
    }

    @Nested
    class GetNotifications {

        @Test
        void returnsAllNotifications() {
            PlaygroundPrincipal principal = TestConstants.principal(1L);
            Notification n1 = createNotification(NotificationTemplate.NEW_FOLLOWER, Map.of("followerId", "user-b"));
            Notification n2 = createNotification(NotificationTemplate.GAME_STARTED, Map.of("gameId", 1L));

            Window<Notification> window = Window.from(List.of(n1, n2), i -> ScrollPosition.offset(), false);
            when(notificationRepository.findByUser_Id(any(), any(), any(), any()))
                    .thenReturn(window);

            Scrollable scrollable = new Scrollable(ScrollPosition.offset(), Limit.of(10), Sort.unsorted());
            Window<Notification> result = service.getNotifications(scrollable, principal);

            assertThat(result.getContent()).hasSize(2);
            assertThat(result.getContent()).containsExactly(n1, n2);
        }
    }

    @Nested
    class ReadNotifications {

        private static final Instant UP_TO = Instant.parse("2026-04-01T18:00:00.123456Z");

        @Test
        void someWereUnread_sendsOneEventWithoutANotification() {
            when(notificationRepository.readUpTo(1L, UP_TO)).thenReturn(3);

            service.readNotifications(UP_TO, TestConstants.principal(1L));

            verify(notificationEventPublisher).publishAfterCommit(new NotificationEvent(1L, null));
            verifyNoMoreInteractions(notificationEventPublisher);
        }

        @Test
        void noneWereUnread_sendsNothing() {
            when(notificationRepository.readUpTo(1L, UP_TO)).thenReturn(0);

            service.readNotifications(UP_TO, TestConstants.principal(1L));

            verifyNoInteractions(notificationEventPublisher);
        }
    }

    private Notification createNotification(NotificationTemplate template, Map<String, Object> tokenMap) {
        Notification notification = new Notification();
        notification.setTemplate(template);
        notification.setTokenMap(tokenMap);
        return notification;
    }
}
