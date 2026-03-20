package com.wilton.playground.core.service.impl;

import static org.mockito.Mockito.verify;

import com.wilton.playground.core.service.dto.event.GameStartedEvent;
import java.time.Instant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.context.ApplicationEventPublisher;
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
    }
}
