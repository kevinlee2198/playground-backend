package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.shared.PlayerStats;
import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.GameRevisionRow;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.dto.event.GameCancelledEvent;
import com.wilton.playground.core.service.dto.event.GameEndedEvent;
import com.wilton.playground.core.service.dto.event.GameParticipantAddedEvent;
import com.wilton.playground.core.service.dto.event.GameParticipantRemovedEvent;
import com.wilton.playground.core.service.dto.event.GameResultChangedEvent;
import com.wilton.playground.core.service.dto.event.GameResultsFinalizedEvent;
import com.wilton.playground.core.service.dto.event.GameResultsUnfinalizedEvent;
import com.wilton.playground.core.service.dto.event.GameScoreUpdatedEvent;
import com.wilton.playground.core.service.dto.event.GameStartedEvent;
import com.wilton.playground.core.service.dto.event.GameStatsChangedEvent;
import com.wilton.playground.core.service.dto.event.GameSubscriptionEvent;
import com.wilton.playground.core.service.dto.event.GameSubscriptionStartedEvent;
import com.wilton.playground.core.service.dto.event.GameUpdatedEvent;
import com.wilton.playground.core.service.dto.event.TeamRosterUpdatedEvent;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Supplier;
import org.hibernate.Hibernate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.function.SingletonSupplier;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

@Service
class GameEventPublisherImpl implements GameEventPublisher {
    private static final Logger log = LoggerFactory.getLogger(GameEventPublisherImpl.class);
    private static final int BUFFER_SIZE = 256;

    private final ConcurrentMap<Long, SinkEntry> sinks = new ConcurrentHashMap<>();
    private final ApplicationEventPublisher applicationEventPublisher;
    private final GameRepository gameRepository;

    @Autowired
    GameEventPublisherImpl(ApplicationEventPublisher applicationEventPublisher, GameRepository gameRepository) {
        this.applicationEventPublisher = applicationEventPublisher;
        this.gameRepository = gameRepository;
    }

    @Override
    public Flux<GameSubscriptionEvent> subscribe(Long gameId) {
        return Flux.defer(() -> join(gameId)
                .asFlux()
                .doFinally(_ -> leave(gameId))
                .onBackpressureBuffer(BUFFER_SIZE, GameEventPublisherImpl::logFallenBehind));
    }

    private static void logFallenBehind(GameSubscriptionEvent event) {
        log.warn(
                "{} did not reach a subscriber that fell {} events behind; its subscription ended",
                event.getClass().getSimpleName(),
                BUFFER_SIZE);
    }

    @Override
    public void publishAfterCommit(GameSubscriptionEvent event) {
        applicationEventPublisher.publishEvent(event);
        pushAfterCommit(event);
    }

    @Override
    public void pushAfterCommit(GameSubscriptionEvent event) {
        currentTransactionEvents().add(event);
    }

    @Override
    public void publishResultChanged(Long gameId) {
        publishAfterCommit(new GameResultChangedEvent(gameId, Instant.now()));
    }

    @Override
    public void pushGameUpdated(Long gameId) {
        TransactionEvents transactionEvents = currentTransactionEvents();
        if (!transactionEvents.hasUpdateOf(gameId)) {
            transactionEvents.add(new GameUpdatedEvent(gameId, Instant.now()));
        }
    }

    @Override
    public void pushStatsChanged(Long gameId, StatCategory category, Supplier<List<? extends PlayerStats>> rows) {
        pushAfterCommit(new GameStatsChangedEvent(gameId, Instant.now(), category, SingletonSupplier.of(rows)));
    }

    private void emit(GameSubscriptionEvent event) {
        SinkEntry entry = sinks.get(event.gameId());
        if (entry == null) {
            return;
        }
        Sinks.EmitResult result = emitOneAtATime(entry.sink(), event);
        if (result.isFailure()) {
            log.warn("{} did not reach its subscribers: {}", event.getClass().getSimpleName(), result);
        }
    }

    private static Sinks.EmitResult emitOneAtATime(
            Sinks.Many<GameSubscriptionEvent> sink, GameSubscriptionEvent event) {
        synchronized (sink) {
            return sink.tryEmitNext(event);
        }
    }

    private Sinks.Many<GameSubscriptionEvent> join(Long gameId) {
        return sinks.compute(gameId, (_, entry) -> {
                    if (entry == null) {
                        return new SinkEntry(Sinks.many().multicast().onBackpressureBuffer(BUFFER_SIZE, false), 1);
                    }
                    return new SinkEntry(entry.sink(), entry.subscribers() + 1);
                })
                .sink();
    }

    private void leave(Long gameId) {
        sinks.compute(
                gameId,
                (_, entry) -> entry.subscribers() == 1 ? null : new SinkEntry(entry.sink(), entry.subscribers() - 1));
    }

    private TransactionEvents currentTransactionEvents() {
        for (TransactionSynchronization synchronization : TransactionSynchronizationManager.getSynchronizations()) {
            if (synchronization instanceof TransactionEvents transactionEvents) {
                return transactionEvents;
            }
        }
        TransactionEvents transactionEvents = new TransactionEvents();
        TransactionSynchronizationManager.registerSynchronization(transactionEvents);
        return transactionEvents;
    }

    private void setRevisionOfLoadedGame(GameRevisionRow raised) {
        Game game = gameRepository.getReferenceById(raised.getGameId());
        if (Hibernate.isInitialized(game)) {
            game.setRevision(raised.getRevision());
        }
    }

    private static boolean changesTheGame(GameSubscriptionEvent event) {
        return switch (event) {
            case GameStartedEvent _,
                    GameEndedEvent _,
                    GameResultsFinalizedEvent _,
                    GameResultsUnfinalizedEvent _,
                    GameResultChangedEvent _,
                    GameCancelledEvent _,
                    GameScoreUpdatedEvent _,
                    GameParticipantAddedEvent _,
                    GameParticipantRemovedEvent _,
                    TeamRosterUpdatedEvent _,
                    GameUpdatedEvent _ -> true;
            case GameSubscriptionStartedEvent _, GameStatsChangedEvent _ -> false;
        };
    }

    private record SinkEntry(Sinks.Many<GameSubscriptionEvent> sink, int subscribers) {}

    private class TransactionEvents implements TransactionSynchronization {
        private final List<GameSubscriptionEvent> events = new ArrayList<>();

        void add(GameSubscriptionEvent event) {
            events.add(event);
        }

        boolean hasUpdateOf(Long gameId) {
            return events.stream()
                    .filter(GameUpdatedEvent.class::isInstance)
                    .anyMatch(update -> update.gameId().equals(gameId));
        }

        @Override
        public void beforeCommit(boolean readOnly) {
            Long[] changedGameIds = events.stream()
                    .filter(GameEventPublisherImpl::changesTheGame)
                    .map(GameSubscriptionEvent::gameId)
                    .distinct()
                    .sorted()
                    .toArray(Long[]::new);
            if (changedGameIds.length > 0) {
                gameRepository
                        .raiseRevisions(changedGameIds)
                        .forEach(GameEventPublisherImpl.this::setRevisionOfLoadedGame);
            }
        }

        @Override
        public void afterCommit() {
            events.forEach(GameEventPublisherImpl.this::emit);
        }
    }
}
