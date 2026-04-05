package com.wilton.playground.notification.service.impl;

import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.wilton.playground.notification.domain.NotificationTemplate;
import com.wilton.playground.notification.repository.NotificationRepository;
import com.wilton.playground.notification.service.NotificationPublisher;
import com.wilton.playground.notification.service.dto.CreateNotificationRequest;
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

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        listener = new UserEventNotificationListener(notificationPublisher, notificationRepository);
    }

    @Nested
    class OnNewFollower {

        @Test
        void publishesNewFollowerNotification() {
            var event = new NewFollowerEvent("target-1", "follower-1");

            listener.onNewFollower(event);

            verify(notificationPublisher)
                    .publish(argThat((CreateNotificationRequest req) ->
                            req.getRecipientId().equals("target-1")
                                    && req.getTemplate() == NotificationTemplate.NEW_FOLLOWER
                                    && req.getTokenMap().get("followerId").equals("follower-1")));
        }
    }

    @Nested
    class OnFollowRequestReceived {

        @Test
        void publishesFollowRequestReceivedNotification() {
            var event = new FollowRequestReceivedEvent("target-1", "requester-1", 99L);

            listener.onFollowRequestReceived(event);

            verify(notificationPublisher)
                    .publish(argThat((CreateNotificationRequest req) ->
                            req.getRecipientId().equals("target-1")
                                    && req.getTemplate() == NotificationTemplate.FOLLOW_REQUEST_RECEIVED
                                    && req.getTokenMap().get("requesterId").equals("requester-1")
                                    && req.getTokenMap().get("requestId").equals(99L)));
        }
    }

    @Nested
    class OnFollowRequestApproved {

        @Test
        void publishesBothApprovedAndNewFollowerNotifications() {
            var event = new FollowRequestApprovedEvent("requester-1", "approver-1");

            listener.onFollowRequestApproved(event);

            verify(notificationPublisher)
                    .publish(argThat((List<CreateNotificationRequest> requests) -> requests.size() == 2
                            && requests.stream()
                                    .anyMatch(r -> r.getTemplate() == NotificationTemplate.FOLLOW_REQUEST_APPROVED
                                            && r.getRecipientId().equals("requester-1")
                                            && r.getTokenMap().get("approverId").equals("approver-1"))
                            && requests.stream()
                                    .anyMatch(r -> r.getTemplate() == NotificationTemplate.NEW_FOLLOWER
                                            && r.getRecipientId().equals("approver-1")
                                            && r.getTokenMap().get("followerId").equals("requester-1"))));
        }
    }

    @Nested
    class OnBulkFollowRequestApproved {

        @Test
        void publishesTwoNotificationsPerApproval() {
            var event = new BulkFollowRequestApprovedEvent(List.of(
                    new FollowRequestApprovedEvent("req-1", "approver-1"),
                    new FollowRequestApprovedEvent("req-2", "approver-1")));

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
        void deletesUnreadNotifications() {
            var event = new FollowRequestCancelledEvent("target-1", "requester-1");

            listener.onFollowRequestCancelled(event);

            verify(notificationRepository).deleteUnreadFollowRequestReceivedNotifications("target-1", "requester-1");
        }
    }
}
