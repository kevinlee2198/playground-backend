package com.wilton.playground.notification.service;

import com.wilton.playground.notification.service.dto.event.NotificationEvent;
import com.wilton.playground.user.PlaygroundPrincipal;
import reactor.core.publisher.Flux;

public interface NotificationEventPublisher {
    Flux<NotificationEvent> events(PlaygroundPrincipal principal);

    void publish(NotificationEvent event);
}
