package com.wilton.playground.notification.service;

import com.wilton.playground.notification.service.dto.event.NotificationEvent;
import reactor.core.publisher.Flux;

public interface NotificationEventPublisher {
    Flux<NotificationEvent> events(String userId);

    void publish(NotificationEvent event);
}
