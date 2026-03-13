package com.wilton.playground.notification.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.notification.NotificationTemplate;
import com.wilton.playground.notification.domain.Notification;
import com.wilton.playground.notification.repository.NotificationRepository;
import com.wilton.playground.notification.service.NotificationEventPublisher;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.BlockedUserContext;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

class NotificationServiceImplTest {

    private NotificationServiceImpl service;

    @Mock
    private NotificationRepository notificationRepository;

    @Mock
    private NotificationEventPublisher notificationEventPublisher;

    @Mock
    private PlaygroundUserRepository playgroundUserRepository;

    @Mock
    private BlockedUserContext blockedUserContext;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new NotificationServiceImpl(
                notificationRepository, notificationEventPublisher, playgroundUserRepository);
    }

    // -------------------------------------------------------------------------
    // getNotifications (no id filter)
    // -------------------------------------------------------------------------

    @Nested
    class GetNotifications {

        @Test
        void filtersOutFriendRequestReceivedFromBlockedUser() {
            PlaygroundPrincipal principal = createPrincipal("user-a");
            Notification blocked =
                    createNotification(NotificationTemplate.FRIEND_REQUEST_RECEIVED, Map.of("senderId", "user-b"));
            Notification allowed =
                    createNotification(NotificationTemplate.FRIEND_REQUEST_RECEIVED, Map.of("senderId", "user-c"));

            Window<Notification> window = Window.from(List.of(blocked, allowed), i -> ScrollPosition.offset(), false);
            when(notificationRepository.findByUser_Id(any(), any(), any(), any()))
                    .thenReturn(window);
            when(blockedUserContext.isBlocked("user-b")).thenReturn(true);
            when(blockedUserContext.isBlocked("user-c")).thenReturn(false);

            Scrollable scrollable = new Scrollable(ScrollPosition.offset(), Limit.of(10), Sort.unsorted());
            Window<Notification> result = service.getNotifications(scrollable, principal, blockedUserContext);

            assertEquals(1, result.getContent().size());
            assertEquals(allowed, result.getContent().get(0));
        }

        @Test
        void filtersOutFriendRequestAcceptedFromBlockedUser() {
            PlaygroundPrincipal principal = createPrincipal("user-a");
            Notification blocked =
                    createNotification(NotificationTemplate.FRIEND_REQUEST_ACCEPTED, Map.of("accepterId", "user-b"));
            Notification allowed =
                    createNotification(NotificationTemplate.FRIEND_REQUEST_ACCEPTED, Map.of("accepterId", "user-c"));

            Window<Notification> window = Window.from(List.of(blocked, allowed), i -> ScrollPosition.offset(), false);
            when(notificationRepository.findByUser_Id(any(), any(), any(), any()))
                    .thenReturn(window);
            when(blockedUserContext.isBlocked("user-b")).thenReturn(true);
            when(blockedUserContext.isBlocked("user-c")).thenReturn(false);

            Scrollable scrollable = new Scrollable(ScrollPosition.offset(), Limit.of(10), Sort.unsorted());
            Window<Notification> result = service.getNotifications(scrollable, principal, blockedUserContext);

            assertEquals(1, result.getContent().size());
            assertEquals(allowed, result.getContent().get(0));
        }

        @Test
        void doesNotFilterGameStartedNotifications() {
            PlaygroundPrincipal principal = createPrincipal("user-a");
            Notification gameStarted = createNotification(NotificationTemplate.GAME_STARTED, Map.of("gameId", 42L));

            Window<Notification> window = Window.from(List.of(gameStarted), i -> ScrollPosition.offset(), false);
            when(notificationRepository.findByUser_Id(any(), any(), any(), any()))
                    .thenReturn(window);

            Scrollable scrollable = new Scrollable(ScrollPosition.offset(), Limit.of(10), Sort.unsorted());
            Window<Notification> result = service.getNotifications(scrollable, principal, blockedUserContext);

            assertEquals(1, result.getContent().size());
            assertEquals(gameStarted, result.getContent().get(0));
        }

        @Test
        void noBlockedUsers_returnsAllNotifications() {
            PlaygroundPrincipal principal = createPrincipal("user-a");
            Notification n1 =
                    createNotification(NotificationTemplate.FRIEND_REQUEST_RECEIVED, Map.of("senderId", "user-b"));
            Notification n2 =
                    createNotification(NotificationTemplate.FRIEND_REQUEST_ACCEPTED, Map.of("accepterId", "user-c"));
            Notification n3 = createNotification(NotificationTemplate.GAME_STARTED, Map.of("gameId", 1L));

            Window<Notification> window = Window.from(List.of(n1, n2, n3), i -> ScrollPosition.offset(), false);
            when(notificationRepository.findByUser_Id(any(), any(), any(), any()))
                    .thenReturn(window);
            when(blockedUserContext.isBlocked(any())).thenReturn(false);

            Scrollable scrollable = new Scrollable(ScrollPosition.offset(), Limit.of(10), Sort.unsorted());
            Window<Notification> result = service.getNotifications(scrollable, principal, blockedUserContext);

            assertEquals(3, result.getContent().size());
        }
    }

    // -------------------------------------------------------------------------
    // Helper methods
    // -------------------------------------------------------------------------

    private PlaygroundPrincipal createPrincipal(String userId) {
        return new PlaygroundPrincipal(
                userId,
                "testuser",
                "test@example.com",
                "Test",
                "User",
                "Test User",
                Set.of(new SimpleGrantedAuthority("ROLE-user")),
                Locale.US);
    }

    private Notification createNotification(NotificationTemplate template, Map<String, Object> tokenMap) {
        Notification notification = new Notification();
        notification.setTemplate(template);
        notification.setTokenMap(tokenMap);
        return notification;
    }
}
