package com.wilton.playground.notification.service.impl;

import static org.mockito.ArgumentMatchers.argThat;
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
                    .publish(argThat((CreateNotificationRequest req) ->
                            req.getRecipientId().equals(1L)
                                    && req.getTemplate() == NotificationTemplate.NEW_FOLLOWER
                                    && req.getTokenMap().get("followerId").equals(2L)));
        }
    }

    @Nested
    class OnFollowRequestReceived {

        @Test
        void publishesFollowRequestReceivedNotification() {
            var event = new FollowRequestReceivedEvent(1L, 2L, 99L);

            listener.onFollowRequestReceived(event);

            verify(notificationPublisher)
                    .publish(argThat((CreateNotificationRequest req) ->
                            req.getRecipientId().equals(1L)
                                    && req.getTemplate() == NotificationTemplate.FOLLOW_REQUEST_RECEIVED
                                    && req.getTokenMap().get("requesterId").equals(2L)
                                    && req.getTokenMap().get("requestId").equals(99L)));
        }
    }

    @Nested
    class OnFollowRequestApproved {

        @Test
        void publishesBothApprovedAndNewFollowerNotifications() {
            var event = new FollowRequestApprovedEvent(1L, 2L);

            listener.onFollowRequestApproved(event);

            verify(notificationPublisher)
                    .publish(argThat((List<CreateNotificationRequest> requests) -> requests.size() == 2
                            && requests.stream()
                                    .anyMatch(r -> r.getTemplate() == NotificationTemplate.FOLLOW_REQUEST_APPROVED
                                            && r.getRecipientId().equals(1L)
                                            && r.getTokenMap().get("approverId").equals(2L))
                            && requests.stream()
                                    .anyMatch(r -> r.getTemplate() == NotificationTemplate.NEW_FOLLOWER
                                            && r.getRecipientId().equals(2L)
                                            && r.getTokenMap().get("followerId").equals(1L))));
        }
    }

    @Nested
    class OnBulkFollowRequestApproved {

        @Test
        void publishesTwoNotificationsPerApproval() {
            var event = new BulkFollowRequestApprovedEvent(
                    List.of(new FollowRequestApprovedEvent(1L, 3L), new FollowRequestApprovedEvent(2L, 3L)));

            listener.onBulkFollowRequestApproved(event);

            verify(notificationPublisher)
                    .publish(argThat((List<CreateNotificationRequest> requests) -> requests.size() == 4));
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
            when(notificationRepository.deleteFollowRequestReceivedNotifications(1L, 2L))
                    .thenReturn(1);

            listener.onFollowRequestCancelled(new FollowRequestCancelledEvent(1L, 2L));

            verify(notificationEventPublisher).publishAfterCommit(new NotificationEvent(1L, null));
        }

        @Test
        void noNotificationWent_noEvent() {
            listener.onFollowRequestCancelled(new FollowRequestCancelledEvent(1L, 2L));

            verifyNoInteractions(notificationEventPublisher);
        }
    }
}
