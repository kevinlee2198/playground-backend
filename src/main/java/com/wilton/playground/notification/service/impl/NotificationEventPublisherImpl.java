package com.wilton.playground.notification.service.impl;

import com.wilton.playground.common.live.LiveEvents;
import com.wilton.playground.notification.service.NotificationEventPublisher;
import com.wilton.playground.notification.service.dto.event.NotificationEvent;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

@Service
class NotificationEventPublisherImpl implements NotificationEventPublisher {
    private final LiveEvents<Long, NotificationEvent> liveEvents = new LiveEvents<>();

    @Override
    public Flux<NotificationEvent> subscribe(Long userId) {
        return liveEvents.subscribe(userId, new NotificationEvent(userId, null));
    }

    @Override
    public void publish(NotificationEvent event) {
        liveEvents.publish(event.userId(), event);
    }
}
