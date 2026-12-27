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
        notificationPublisher.publish(CreateNotificationRequest.builder()
                .template(NotificationTemplate.NEW_FOLLOWER)
                .recipientId(event.recipientId())
                .tokenMap(Map.of("followerId", event.followerId()))
                .build());
    }

    @ApplicationModuleListener
    public void onFollowRequestReceived(FollowRequestReceivedEvent event) {
        log.debug("Processing follow request notification for recipient {}", event.recipientId());
        notificationPublisher.publish(CreateNotificationRequest.builder()
                .template(NotificationTemplate.FOLLOW_REQUEST_RECEIVED)
                .recipientId(event.recipientId())
                .tokenMap(Map.of("requesterId", event.requesterId(), "requestId", event.requestId()))
                .build());
    }

    @ApplicationModuleListener
    public void onFollowRequestApproved(FollowRequestApprovedEvent event) {
        log.debug("Processing follow request approved notifications for requester {}", event.requesterId());
        notificationPublisher.publish(List.of(
                CreateNotificationRequest.builder()
                        .template(NotificationTemplate.FOLLOW_REQUEST_APPROVED)
                        .recipientId(event.requesterId())
                        .tokenMap(Map.of("approverId", event.approverId()))
                        .build(),
                CreateNotificationRequest.builder()
                        .template(NotificationTemplate.NEW_FOLLOWER)
                        .recipientId(event.approverId())
                        .tokenMap(Map.of("followerId", event.requesterId()))
                        .build()));
    }

    @ApplicationModuleListener
    public void onBulkFollowRequestApproved(BulkFollowRequestApprovedEvent event) {
        log.debug(
                "Processing bulk follow request approved notifications for {} approvals",
                event.approvals().size());
        List<CreateNotificationRequest> requests = new ArrayList<>();
        for (FollowRequestApprovedEvent approval : event.approvals()) {
            requests.add(CreateNotificationRequest.builder()
                    .template(NotificationTemplate.FOLLOW_REQUEST_APPROVED)
                    .recipientId(approval.requesterId())
                    .tokenMap(Map.of("approverId", approval.approverId()))
                    .build());
            requests.add(CreateNotificationRequest.builder()
                    .template(NotificationTemplate.NEW_FOLLOWER)
                    .recipientId(approval.approverId())
                    .tokenMap(Map.of("followerId", approval.requesterId()))
                    .build());
        }
        if (!requests.isEmpty()) {
            notificationPublisher.publish(requests);
        }
    }

    @ApplicationModuleListener
    public void onFollowRequestCancelled(FollowRequestCancelledEvent event) {
        log.debug(
                "Cleaning up follow request notifications for target {} requester {}",
                event.targetId(),
                event.requesterId());
        int deleted =
                notificationRepository.deleteFollowRequestReceivedNotifications(event.targetId(), event.requesterId());
        if (deleted > 0) {
            notificationEventPublisher.publishAfterCommit(new NotificationEvent(event.targetId(), null));
        }
    }
}
