package com.wilton.playground.core.service.impl;

import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.dto.event.GameSubscriptionEvent;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

@Service
public class GameEventPublisherImpl implements GameEventPublisher {
    private final Map<Long, Sinks.Many<GameSubscriptionEvent>> sinks = new ConcurrentHashMap<>();

    @Override
    public Flux<GameSubscriptionEvent> subscribe(Long gameId) {
        return sink(gameId).asFlux().doFinally(signal -> cleanupIfEmpty(gameId));
    }

    @Override
    public void publish(GameSubscriptionEvent event) {
        Sinks.Many<GameSubscriptionEvent> sink = sinks.get(event.gameId());
        if (sink != null) {
            sink.tryEmitNext(event);
        }
    }

    private Sinks.Many<GameSubscriptionEvent> sink(Long gameId) {
        return sinks.computeIfAbsent(gameId, id -> Sinks.many().multicast().onBackpressureBuffer());
    }

    private void cleanupIfEmpty(Long gameId) {
        Sinks.Many<GameSubscriptionEvent> sink = sinks.get(gameId);
        if (sink != null && sink.currentSubscriberCount() == 0) {
            sinks.remove(gameId, sink);
        }
    }
}
