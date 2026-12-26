package com.wilton.playground.notification.service.impl;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.notification.service.NotificationEventPublisher;
import com.wilton.playground.notification.service.dto.event.NotificationEvent;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

@Service
class NotificationEventPublisherImpl implements NotificationEventPublisher {
    private static final int BUFFER_SIZE = 256;

    private final ConcurrentMap<Long, SinkEntry> sinks = new ConcurrentHashMap<>();

    @Override
    public Flux<NotificationEvent> events(PlaygroundPrincipal principal) {
        return Flux.defer(() -> join(principal.id()).asFlux().doFinally(_ -> leave(principal.id())));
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
        return sinks.computeIfAbsent(userId, _ -> new SinkEntry(newSink(), 0)).sink();
    }

    private Sinks.Many<NotificationEvent> join(Long userId) {
        return sinks.compute(userId, (_, entry) -> {
                    if (entry == null) {
                        return new SinkEntry(newSink(), 1);
                    }
                    return new SinkEntry(entry.sink(), entry.subscribers() + 1);
                })
                .sink();
    }

    private void leave(Long userId) {
        sinks.compute(
                userId,
                (_, entry) -> entry.subscribers() == 1 ? null : new SinkEntry(entry.sink(), entry.subscribers() - 1));
    }

    private static Sinks.Many<NotificationEvent> newSink() {
        return Sinks.many().multicast().onBackpressureBuffer(BUFFER_SIZE, false);
    }

    private record SinkEntry(Sinks.Many<NotificationEvent> sink, int subscribers) {}
}
