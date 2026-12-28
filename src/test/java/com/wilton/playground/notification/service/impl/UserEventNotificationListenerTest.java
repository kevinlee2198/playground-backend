package com.wilton.playground.notification.service.impl;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.notification.domain.NotificationTemplate;
import com.wilton.playground.notification.repository.NotificationRepository;
import com.wilton.playground.notification.service.NotificationEventPublisher;
import com.wilton.playground.notification.service.NotificationPublisher;
import com.wilton.playground.notification.service.dto.CreateNotificationRequest;
import com.wilton.playground.notification.service.dto.event.NotificationEvent;
import com.wilton.playground.user.service.dto.event.BulkFollowRequestApprovedEvent;
import com.wilton.playground.user.service.dto.event.FollowRequestApprovedEvent;
import com.wilton.playground.user.service.dto.event.FollowRequestCancelledEvent;
import com.wilton.playground.user.service.dto.event.FollowRequestReceivedEvent;
import com.wilton.playground.user.service.dto.event.NewFollowerEvent;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class UserEventNotificationListenerTest {

    private UserEventNotificationListener listener;

    @Mock
    private NotificationPublisher notificationPublisher;

    @Mock
    private NotificationRepository notificationRepository;

    @Mock
    private NotificationEventPublisher notificationEventPublisher;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        listener = new UserEventNotificationListener(
                notificationPublisher, notificationRepository, notificationEventPublisher);
    }

    @Nested
    class OnNewFollower {

        @Test
        void publishesNewFollowerNotification() {
            var event = new NewFollowerEvent(1L, 2L);

            listener.onNewFollower(event);

            verify(notificationPublisher)
                    .publish(new CreateNotificationRequest(
                            event.eventId(), NotificationTemplate.NEW_FOLLOWER, 1L, Map.of("followerId", 2L)));
        }
    }

    @Nested
    class OnFollowRequestReceived {

        @Test
        void publishesFollowRequestReceivedNotification() {
            var event = new FollowRequestReceivedEvent(1L, 2L, 99L);

            listener.onFollowRequestReceived(event);

            verify(notificationPublisher)
                    .publish(new CreateNotificationRequest(
                            event.eventId(),
                            NotificationTemplate.FOLLOW_REQUEST_RECEIVED,
                            1L,
                            Map.of("requesterId", 2L, "requestId", 99L)));
        }
    }

    @Nested
    class OnFollowRequestApproved {

        @Test
        void publishesBothApprovedAndNewFollowerNotifications() {
            var event = new FollowRequestApprovedEvent(1L, 2L);

            listener.onFollowRequestApproved(event);

            verify(notificationPublisher).publish(List.of(approved(event), newFollower(event)));
        }
    }

    @Nested
    class OnBulkFollowRequestApproved {

        @Test
        void publishesTwoNotificationsPerApproval_eachWithTheIdOfItsApproval() {
            var first = new FollowRequestApprovedEvent(1L, 3L);
            var second = new FollowRequestApprovedEvent(2L, 3L);

            listener.onBulkFollowRequestApproved(new BulkFollowRequestApprovedEvent(List.of(first, second)));

            verify(notificationPublisher)
                    .publish(List.of(approved(first), newFollower(first), approved(second), newFollower(second)));
        }

        @Test
        void doesNothingWhenApprovalsListIsEmpty() {
            var event = new BulkFollowRequestApprovedEvent(List.of());

            listener.onBulkFollowRequestApproved(event);

            verifyNoInteractions(notificationPublisher);
        }
    }

    @Nested
    class OnFollowRequestCancelled {

        @Test
        void aNotificationWent_thePersonGetsAnEventWithoutANotification() {
            when(notificationRepository.deleteFollowRequestReceivedNotifications(1L, 99L))
                    .thenReturn(1);

            listener.onFollowRequestCancelled(new FollowRequestCancelledEvent(1L, 99L));

            verify(notificationEventPublisher).publishAfterCommit(new NotificationEvent(1L, null));
        }

        @Test
        void noNotificationWent_noEvent() {
            listener.onFollowRequestCancelled(new FollowRequestCancelledEvent(1L, 99L));

            verifyNoInteractions(notificationEventPublisher);
        }
    }

    private static CreateNotificationRequest approved(FollowRequestApprovedEvent event) {
        return new CreateNotificationRequest(
                event.eventId(),
                NotificationTemplate.FOLLOW_REQUEST_APPROVED,
                event.requesterId(),
                Map.of("approverId", event.approverId()));
    }

    private static CreateNotificationRequest newFollower(FollowRequestApprovedEvent event) {
        return new CreateNotificationRequest(
                event.eventId(),
                NotificationTemplate.NEW_FOLLOWER,
                event.approverId(),
                Map.of("followerId", event.requesterId()));
    }
}
