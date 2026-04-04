package com.wilton.playground.notification.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.notification.domain.Notification;
import com.wilton.playground.notification.repository.NotificationRepository;
import com.wilton.playground.notification.service.NotificationService;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Window;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * This class does not need cerbos auth checks
 * See https://www.cerbos.dev/blog/filtering-database-results-with-cerbos-query-plans
 */
@Service
public class NotificationServiceImpl implements NotificationService {
    private final NotificationRepository notificationRepository;

    @Autowired
    public NotificationServiceImpl(NotificationRepository notificationRepository) {
        this.notificationRepository = notificationRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public Window<Notification> getNotifications(Scrollable scrollable, PlaygroundPrincipal principal) {
        return notificationRepository.findByUser_Id(
                principal.id(), scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    @Transactional(readOnly = true)
    public Window<Notification> getNotifications(Set<Long> ids, Scrollable scrollable, PlaygroundPrincipal principal) {
        return notificationRepository.findByIdInAndUser_Id(
                ids, principal.id(), scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    @Transactional
    public List<Notification> readNotifications(Set<Long> ids, PlaygroundPrincipal principal) {
        var s = Scrollable.ofSize(ids.size());
        List<Notification> notifications = notificationRepository
                .findByIdInAndUser_Id(ids, principal.id(), s.position(), s.limit(), s.sort())
                .getContent();
        notifications.forEach(Notification::read);
        return notificationRepository.saveAll(notifications);
    }
}
