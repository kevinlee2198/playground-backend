package com.wilton.playground.notification.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.notification.domain.Notification;
import com.wilton.playground.notification.repository.NotificationRepository;
import com.wilton.playground.notification.service.NotificationService;
import com.wilton.playground.notification.service.dto.CreateNotificationRequest;
import com.wilton.playground.notification.service.dto.RenderedNotification;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Window;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;

@Service
public class NotificationServiceImpl implements NotificationService {
    private final NotificationRepository notificationRepository;
    private final PlaygroundUserRepository playgroundUserRepository;
    private final SpringTemplateEngine templateEngine;

    @Autowired
    public NotificationServiceImpl(
            NotificationRepository notificationRepository,
            PlaygroundUserRepository playgroundUserRepository,
            SpringTemplateEngine templateEngine) {
        this.notificationRepository = notificationRepository;
        this.playgroundUserRepository = playgroundUserRepository;
        this.templateEngine = templateEngine;
    }

    @Override
    @Transactional(readOnly = true)
    public Window<RenderedNotification> getNotifications(Scrollable scrollable, PlaygroundPrincipal principal) {
        Window<Notification> notifications = notificationRepository.findByUserId(
                principal.id(), scrollable.position(), scrollable.limit(), scrollable.sort());
        List<RenderedNotification> renderedNotifications = render(notifications, principal.locale());
        return Window.from(renderedNotifications, notifications::positionAt, notifications.hasNext());
    }

    @Override
    @Transactional
    public void createNotification(CreateNotificationRequest request) {
        createNotification(List.of(request));
    }

    @Override
    @Transactional
    public void createNotification(List<CreateNotificationRequest> requests) {
        List<Notification> notifications = requests.stream().map(this::convert).toList();
        notificationRepository.saveAll(notifications); // todo - probably should move this to an async process
    }

    private Notification convert(CreateNotificationRequest request) {
        Notification notification = new Notification();
        notification.setTemplate(request.getTemplate());
        notification.setTokenMap(request.getTokenMap());
        notification.setUser(playgroundUserRepository.getReferenceById(request.getRecipientId()));
        notification.setRead(false);
        return notification;
    }

    @Override
    @Transactional(readOnly = true)
    public List<RenderedNotification> readNotifications(Set<Long> ids, PlaygroundPrincipal principal) {
        List<Notification> notifications = notificationRepository.findByIdInAndUserId(ids, principal.id());
        notifications.forEach(Notification::read);
        notifications = notificationRepository.saveAll(notifications);
        return render(notifications, principal.locale());
    }

    private List<RenderedNotification> render(Iterable<Notification> notifications, Locale locale) {
        List<RenderedNotification> renderedNotifications = new ArrayList<>();

        for (Notification notification : notifications) {
            Context context = new Context(locale);
            context.setVariables(notification.getTokenMap());

            RenderedNotification renderedNotification = new RenderedNotification();
            renderedNotification.setId(notification.getId());
            renderedNotification.setRead(notification.isRead());
            renderedNotification.setBody(templateEngine.process(
                    "notification/" + notification.getTemplate().getTemplateKey(), context));
            renderedNotification.setCreatedDate(notification.getCreatedDate());
            renderedNotifications.add(renderedNotification);
        }
        return renderedNotifications;
    }
}
