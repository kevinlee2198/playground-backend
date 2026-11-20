package com.wilton.playground.core.service.impl;

import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.dto.event.GameResultChangedEvent;
import com.wilton.playground.core.service.dto.event.GameSubscriptionEvent;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

@Service
public class GameEventPublisherImpl implements GameEventPublisher {
    private final Map<Long, Sinks.Many<GameSubscriptionEvent>> sinks = new ConcurrentHashMap<>();
    private final ApplicationEventPublisher applicationEventPublisher;

    @Autowired
    public GameEventPublisherImpl(ApplicationEventPublisher applicationEventPublisher) {
        this.applicationEventPublisher = applicationEventPublisher;
    }

    @Override
    public Flux<GameSubscriptionEvent> subscribe(Long gameId) {
        return sink(gameId).asFlux().doFinally(signal -> cleanupIfEmpty(gameId));
    }

    @Override
    public void publish(GameSubscriptionEvent event) {
        Sinks.Many<GameSubscriptionEvent> sink = sinks.get(event.gameId());
        if (sink != null) {
            // A Sinks.many() sink refuses an emit from a second thread while one is in progress (FAIL_NON_SERIALIZED),
            // losing the event; publishes arrive from separate after-commit threads, so they take turns.
            synchronized (sink) {
                sink.tryEmitNext(event);
            }
        }
    }

    @Override
    public void publishAfterCommit(GameSubscriptionEvent event) {
        applicationEventPublisher.publishEvent(event);
        pushAfterCommit(event);
    }

    @Override
    public void pushAfterCommit(GameSubscriptionEvent event) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                publish(event);
            }
        });
    }

    @Override
    public void publishResultChanged(Long gameId) {
        publishAfterCommit(new GameResultChangedEvent(gameId, Instant.now()));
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
