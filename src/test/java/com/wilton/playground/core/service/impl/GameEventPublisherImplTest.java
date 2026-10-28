package com.wilton.playground.core.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.wilton.playground.core.service.dto.event.GameResultChangedEvent;
import com.wilton.playground.core.service.dto.event.GameStartedEvent;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import reactor.test.StepVerifier;

class GameEventPublisherImplTest {

    @Mock
    private ApplicationEventPublisher applicationEventPublisher;

    private GameEventPublisherImpl publisher;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        publisher = new GameEventPublisherImpl(applicationEventPublisher);
    }

    @Nested
    class Publish {
        @Test
        void subscribe_receivesPublishedEvents() {
            var event = new GameStartedEvent(1L, Instant.now());

            StepVerifier.create(publisher.subscribe(1L).take(1))
                    .then(() -> publisher.publish(event))
                    .expectNext(event)
                    .verifyComplete();
        }

        @Test
        void subscribe_isolatesGameIds() {
            var event1 = new GameStartedEvent(1L, Instant.now());
            var event2 = new GameStartedEvent(2L, Instant.now());

            StepVerifier.create(publisher.subscribe(1L).take(1))
                    .then(() -> {
                        publisher.publish(event2);
                        publisher.publish(event1);
                    })
                    .expectNext(event1)
                    .verifyComplete();
        }

        @Test
        void publish_noSubscribers_doesNotThrow() {
            var event = new GameStartedEvent(1L, Instant.now());
            publisher.publish(event);
        }
    }

    @Nested
    class PublishAfterCommit {
        @BeforeEach
        void setUp() {
            TransactionSynchronizationManager.initSynchronization();
        }

        @AfterEach
        void tearDown() {
            TransactionSynchronizationManager.clearSynchronization();
        }

        @Test
        void firesSpringEventImmediately() {
            var event = new GameStartedEvent(1L, Instant.now());

            publisher.publishAfterCommit(event);

            verify(applicationEventPublisher).publishEvent(event);
        }

        @Test
        void publishResultChanged_firesOneSpringEventAndPushesToTheSinkOnlyAfterCommit() {
            List<TransactionSynchronization> synchronizations = new ArrayList<>();
            StepVerifier.create(publisher.subscribe(1L).take(1))
                    .then(() -> {
                        publisher.publishResultChanged(1L);
                        synchronizations.addAll(TransactionSynchronizationManager.getSynchronizations());
                        // Nothing reaches the sink before the commit callback runs.
                        assertThat(synchronizations).hasSize(1);
                        synchronizations.getFirst().afterCommit();
                    })
                    .assertNext(event -> {
                        assertThat(event).isInstanceOf(GameResultChangedEvent.class);
                        assertThat(event.gameId()).isEqualTo(1L);
                        assertThat(event.occurredAt()).isNotNull();
                    })
                    .verifyComplete();

            ArgumentCaptor<GameResultChangedEvent> captor = ArgumentCaptor.forClass(GameResultChangedEvent.class);
            verify(applicationEventPublisher, times(1)).publishEvent(captor.capture());
            assertThat(captor.getValue().gameId()).isEqualTo(1L);
        }

        @Test
        void publishResultChanged_doesNotReachTheSinkWithoutCommit() {
            StepVerifier.create(publisher.subscribe(1L).take(Duration.ofMillis(200)))
                    .then(() -> publisher.publishResultChanged(1L))
                    .expectNextCount(0)
                    .verifyComplete();
        }
    }
}
