package com.wilton.playground.notification.service.impl;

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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

@Component
class UserEventNotificationListener {

    private static final Logger log = LoggerFactory.getLogger(UserEventNotificationListener.class);

    private final NotificationPublisher notificationPublisher;
    private final NotificationRepository notificationRepository;
    private final NotificationEventPublisher notificationEventPublisher;

    @Autowired
    UserEventNotificationListener(
            NotificationPublisher notificationPublisher,
            NotificationRepository notificationRepository,
            NotificationEventPublisher notificationEventPublisher) {
        this.notificationPublisher = notificationPublisher;
        this.notificationRepository = notificationRepository;
        this.notificationEventPublisher = notificationEventPublisher;
    }

    @ApplicationModuleListener
    public void onNewFollower(NewFollowerEvent event) {
        log.debug("Processing new follower notification for recipient {}", event.recipientId());
        notificationPublisher.publish(new CreateNotificationRequest(
                event.eventId(),
                NotificationTemplate.NEW_FOLLOWER,
                event.recipientId(),
                Map.of("followerId", event.followerId())));
    }

    @ApplicationModuleListener
    public void onFollowRequestReceived(FollowRequestReceivedEvent event) {
        log.debug("Processing follow request notification for recipient {}", event.recipientId());
        notificationPublisher.publish(new CreateNotificationRequest(
                event.eventId(),
                NotificationTemplate.FOLLOW_REQUEST_RECEIVED,
                event.recipientId(),
                Map.of("requesterId", event.requesterId(), "requestId", event.requestId())));
    }

    @ApplicationModuleListener
    public void onFollowRequestApproved(FollowRequestApprovedEvent event) {
        log.debug("Processing follow request approved notifications for requester {}", event.requesterId());
        notificationPublisher.publish(requests(event));
    }

    @ApplicationModuleListener
    public void onBulkFollowRequestApproved(BulkFollowRequestApprovedEvent event) {
        log.debug(
                "Processing bulk follow request approved notifications for {} approvals",
                event.approvals().size());
        List<CreateNotificationRequest> requests = new ArrayList<>();
        for (FollowRequestApprovedEvent approval : event.approvals()) {
            requests.addAll(requests(approval));
        }
        if (!requests.isEmpty()) {
            notificationPublisher.publish(requests);
        }
    }

    private static List<CreateNotificationRequest> requests(FollowRequestApprovedEvent approval) {
        return List.of(
                new CreateNotificationRequest(
                        approval.eventId(),
                        NotificationTemplate.FOLLOW_REQUEST_APPROVED,
                        approval.requesterId(),
                        Map.of("approverId", approval.approverId())),
                new CreateNotificationRequest(
                        approval.eventId(),
                        NotificationTemplate.NEW_FOLLOWER,
                        approval.approverId(),
                        Map.of("followerId", approval.requesterId())));
    }

    @ApplicationModuleListener
    public void onFollowRequestCancelled(FollowRequestCancelledEvent event) {
        log.debug(
                "Cleaning up follow request notifications for target {} request {}",
                event.targetId(),
                event.requestId());
        int deleted =
                notificationRepository.deleteFollowRequestReceivedNotifications(event.targetId(), event.requestId());
        if (deleted > 0) {
            notificationEventPublisher.publishAfterCommit(new NotificationEvent(event.targetId(), null));
        }
    }
}
