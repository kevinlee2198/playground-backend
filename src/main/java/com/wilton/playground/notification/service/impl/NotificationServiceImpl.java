package com.wilton.playground.notification.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.notification.domain.Notification;
import com.wilton.playground.notification.repository.NotificationRepository;
import com.wilton.playground.notification.service.NotificationEventPublisher;
import com.wilton.playground.notification.service.NotificationService;
import com.wilton.playground.notification.service.dto.event.NotificationEvent;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Window;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class NotificationServiceImpl implements NotificationService {
    private final NotificationRepository notificationRepository;
    private final NotificationEventPublisher notificationEventPublisher;

    @Autowired
    NotificationServiceImpl(
            NotificationRepository notificationRepository, NotificationEventPublisher notificationEventPublisher) {
        this.notificationRepository = notificationRepository;
        this.notificationEventPublisher = notificationEventPublisher;
    }

    @Override
    @Transactional(readOnly = true)
    public Window<Notification> getNotifications(Scrollable scrollable, PlaygroundPrincipal principal) {
        return notificationRepository.findByUser_Id(
                principal.id(), scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Notification> getNotification(Long id, PlaygroundPrincipal principal) {
        return notificationRepository.findByIdAndUser_Id(id, principal.id());
    }

    @Override
    @Transactional(readOnly = true)
    public int countUnread(PlaygroundPrincipal principal) {
        return notificationRepository.countByUser_IdAndIsReadFalse(principal.id());
    }

    @Override
    @Transactional
    public List<Notification> readNotifications(Set<Long> ids, PlaygroundPrincipal principal) {
        var s = Scrollable.ofSize(ids.size());
        List<Notification> notifications = notificationRepository
                .findByIdInAndUser_Id(ids, principal.id(), s.position(), s.limit(), s.sort())
                .getContent();
        notifications.forEach(Notification::read);
        notificationEventPublisher.publishAfterCommit(new NotificationEvent(principal.id(), null));
        return notificationRepository.saveAll(notifications);
    }
}
