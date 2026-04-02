package com.wilton.playground.notification.service.impl;

import com.wilton.playground.notification.service.NotificationPublisher;
import com.wilton.playground.notification.service.dto.CreateNotificationRequest;
import com.wilton.playground.notification.service.impl.dto.CreateNotificationApplicationEvent;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

@Service
public class NotificationPublisherImpl implements NotificationPublisher {
    private final ApplicationEventPublisher applicationEventPublisher;

    @Autowired
    public NotificationPublisherImpl(ApplicationEventPublisher applicationEventPublisher) {
        this.applicationEventPublisher = applicationEventPublisher;
    }

    @Override
    public void publish(CreateNotificationRequest request) {
        publish(List.of(request));
    }

    @Override
    public void publish(List<CreateNotificationRequest> requests) {
        applicationEventPublisher.publishEvent(new CreateNotificationApplicationEvent(requests));
    }
}
