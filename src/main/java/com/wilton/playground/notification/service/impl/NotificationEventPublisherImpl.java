package com.wilton.playground.notification.service.impl;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.notification.service.NotificationEventPublisher;
import com.wilton.playground.notification.service.dto.event.NotificationEvent;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

@Service
public class NotificationEventPublisherImpl implements NotificationEventPublisher {
    private final Map<Long, Sinks.Many<NotificationEvent>> SINKS = new ConcurrentHashMap<>();

    @Override
    public Flux<NotificationEvent> events(PlaygroundPrincipal principal) {
        return sink(principal.id()).asFlux().doFinally(signal -> cleanupIfEmpty(principal.id()));
    }

    @Override
    public void publish(NotificationEvent event) {
        Sinks.Many<NotificationEvent> sink = sink(event.getUserId());
        // A Sinks.many() sink refuses an emit from a second thread while one is in progress (FAIL_NON_SERIALIZED),
        // losing the event; publishes arrive from separate after-commit threads, so they take turns.
        synchronized (sink) {
            sink.tryEmitNext(event);
        }
    }

    private Sinks.Many<NotificationEvent> sink(Long userId) {
        return SINKS.computeIfAbsent(userId, id -> Sinks.many().multicast().onBackpressureBuffer());
    }

    private void cleanupIfEmpty(Long userId) {
        Sinks.Many<NotificationEvent> sink = SINKS.get(userId);
        if (sink != null && sink.currentSubscriberCount() == 0) {
            SINKS.remove(userId);
        }
    }
}
