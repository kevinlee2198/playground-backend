package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.live.LiveEvents;
import com.wilton.playground.common.shared.AthleteStats;
import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.GameRevisionRow;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.dto.event.GameAudienceChangedEvent;
import com.wilton.playground.core.service.dto.event.GameChangedEvent;
import com.wilton.playground.core.service.dto.event.GameStatsChangedEvent;
import com.wilton.playground.core.service.dto.event.GameSubscriberRoleLostEvent;
import com.wilton.playground.core.service.dto.event.GameSubscriptionEvent;
import com.wilton.playground.core.service.dto.event.GameSubscriptionStartedEvent;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import org.hibernate.Hibernate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.function.SingletonSupplier;
import reactor.core.publisher.Flux;

@Service
class GameEventPublisherImpl implements GameEventPublisher {
    private final LiveEvents<Long, GameSubscriptionEvent> liveEvents = new LiveEvents<>();
    private final GameRepository gameRepository;

    @Autowired
    GameEventPublisherImpl(GameRepository gameRepository) {
        this.gameRepository = gameRepository;
    }

    @Override
    public Flux<GameSubscriptionEvent> subscribe(Long gameId, Long subscriberId) {
        return liveEvents.subscribe(
                gameId, new GameSubscriptionStartedEvent(gameId), event -> isFor(subscriberId, event));
    }

    private static boolean isFor(Long subscriberId, GameSubscriptionEvent event) {
        return !(event instanceof GameSubscriberRoleLostEvent lost)
                || lost.subscriberId().equals(subscriberId);
    }

    @Override
    public void pushGameChanged(Long gameId) {
        currentTransactionEvents().add(new GameChangedEvent(gameId));
    }

    @Override
    public void pushStatsChanged(Long gameId, StatCategory category, Supplier<List<? extends AthleteStats>> rows) {
        currentTransactionEvents().add(new GameStatsChangedEvent(gameId, category, SingletonSupplier.of(rows)));
    }

    @Override
    public void pushRoleLost(Long userId) {
        currentTransactionEvents().addRoleLost(userId);
    }

    @Override
    public void pushAudienceChanged(Collection<Long> gameIds) {
        currentTransactionEvents().addAudienceChanged(gameIds);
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

    private class TransactionEvents implements TransactionSynchronization {
        private final Set<GameSubscriptionEvent> events = new LinkedHashSet<>();
        private final Set<Long> roleLostUserIds = new LinkedHashSet<>();
        private final Set<Long> audienceChangedGameIds = new LinkedHashSet<>();

        void add(GameSubscriptionEvent event) {
            events.add(event);
        }

        void addRoleLost(Long userId) {
            roleLostUserIds.add(userId);
        }

        void addAudienceChanged(Collection<Long> gameIds) {
            audienceChangedGameIds.addAll(gameIds);
        }

        @Override
        public void beforeCommit(boolean readOnly) {
            Long[] changedGameIds = events.stream()
                    .filter(GameChangedEvent.class::isInstance)
                    .map(GameSubscriptionEvent::gameId)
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
            roleLostUserIds.forEach(
                    userId -> liveEvents.publishToEveryKey(gameId -> new GameSubscriberRoleLostEvent(gameId, userId)));
            audienceChangedGameIds.forEach(gameId -> liveEvents.publish(gameId, new GameAudienceChangedEvent(gameId)));
            events.forEach(event -> liveEvents.publish(event.gameId(), event));
        }
    }
}
