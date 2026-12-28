package com.wilton.playground.notification.service.impl;

import com.wilton.playground.core.service.GameInvitationService;
import com.wilton.playground.notification.domain.Notification;
import com.wilton.playground.notification.domain.NotificationTemplate;
import com.wilton.playground.notification.repository.NotificationRepository;
import com.wilton.playground.notification.service.NotificationEventPublisher;
import com.wilton.playground.notification.service.NotificationPublisher;
import com.wilton.playground.notification.service.dto.CreateNotificationRequest;
import com.wilton.playground.notification.service.dto.event.NotificationEvent;
import com.wilton.playground.user.repository.FollowRepository;
import com.wilton.playground.user.repository.FollowRequestRepository;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
class NotificationPublisherImpl implements NotificationPublisher {
    private final NotificationRepository notificationRepository;
    private final NotificationEventPublisher notificationEventPublisher;
    private final PlaygroundUserRepository playgroundUserRepository;
    private final FollowRepository followRepository;
    private final FollowRequestRepository followRequestRepository;
    private final GameInvitationService gameInvitationService;

    @Autowired
    NotificationPublisherImpl(
            NotificationRepository notificationRepository,
            NotificationEventPublisher notificationEventPublisher,
            PlaygroundUserRepository playgroundUserRepository,
            FollowRepository followRepository,
            FollowRequestRepository followRequestRepository,
            GameInvitationService gameInvitationService) {
        this.notificationRepository = notificationRepository;
        this.notificationEventPublisher = notificationEventPublisher;
        this.playgroundUserRepository = playgroundUserRepository;
        this.followRepository = followRepository;
        this.followRequestRepository = followRequestRepository;
        this.gameInvitationService = gameInvitationService;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void publish(CreateNotificationRequest request) {
        publish(List.of(request));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void publish(List<CreateNotificationRequest> requests) {
        Set<UUID> causeIds =
                requests.stream().map(CreateNotificationRequest::causeId).collect(Collectors.toSet());
        Set<Identity> written = notificationRepository.findByCauseIdIn(causeIds).stream()
                .map(Identity::of)
                .collect(Collectors.toSet());
        List<Notification> notifications = requests.stream()
                .filter(request -> written.add(Identity.of(request)))
                .filter(this::isStillSo)
                .map(this::convert)
                .toList();
        for (Notification notification : notificationRepository.saveAll(notifications)) {
            notificationEventPublisher.publishAfterCommit(
                    new NotificationEvent(notification.getUser().getId(), notification.getId()));
        }
    }

    private boolean isStillSo(CreateNotificationRequest request) {
        Long recipientId = request.recipientId();
        return switch (request.template()) {
            case NEW_FOLLOWER ->
                followRepository.existsByFollower_IdAndFollowing_Id(idToken(request, "followerId"), recipientId);
            case FOLLOW_REQUEST_APPROVED ->
                followRepository.existsByFollower_IdAndFollowing_Id(recipientId, idToken(request, "approverId"));
            case FOLLOW_REQUEST_RECEIVED -> followRequestRepository.existsById(idToken(request, "requestId"));
            case GAME_INVITATION_RECEIVED ->
                !gameInvitationService
                        .getInvitationsByIds(Set.of(idToken(request, "invitationId")))
                        .isEmpty();
            default -> true;
        };
    }

    private static Long idToken(CreateNotificationRequest request, String name) {
        return ((Number) request.tokenMap().get(name)).longValue();
    }

    private Notification convert(CreateNotificationRequest request) {
        Notification notification = new Notification();
        notification.setCauseId(request.causeId());
        notification.setTemplate(request.template());
        notification.setTokenMap(request.tokenMap());
        notification.setUser(playgroundUserRepository.getReferenceById(request.recipientId()));
        notification.setRead(false);
        return notification;
    }

    private record Identity(UUID causeId, Long recipientId, NotificationTemplate template) {

        static Identity of(CreateNotificationRequest request) {
            return new Identity(request.causeId(), request.recipientId(), request.template());
        }

        static Identity of(Notification notification) {
            return new Identity(
                    notification.getCauseId(), notification.getUser().getId(), notification.getTemplate());
        }
    }
}
