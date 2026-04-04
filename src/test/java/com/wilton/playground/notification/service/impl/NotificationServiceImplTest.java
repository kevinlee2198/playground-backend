package com.wilton.playground.notification.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.notification.domain.Notification;
import com.wilton.playground.notification.domain.NotificationTemplate;
import com.wilton.playground.notification.repository.NotificationRepository;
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

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new NotificationServiceImpl(notificationRepository);
    }

    @Nested
    class GetNotifications {

        @Test
        void returnsAllNotifications() {
            PlaygroundPrincipal principal = createPrincipal("user-a");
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
