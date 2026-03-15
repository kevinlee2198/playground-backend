package com.wilton.playground.core.service.impl;

import com.wilton.playground.core.service.dto.event.GameStartedEvent;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

class GameEventPublisherImplTest {

    @Test
    void subscribe_receivesPublishedEvents() {
        var publisher = new GameEventPublisherImpl();
        var event = new GameStartedEvent(1L, Instant.now());

        StepVerifier.create(publisher.subscribe(1L).take(1))
                .then(() -> publisher.publish(event))
                .expectNext(event)
                .verifyComplete();
    }

    @Test
    void subscribe_isolatesGameIds() {
        var publisher = new GameEventPublisherImpl();
        var event1 = new GameStartedEvent(1L, Instant.now());
        var event2 = new GameStartedEvent(2L, Instant.now());

        StepVerifier.create(publisher.subscribe(1L).take(1))
                .then(() -> {
                    publisher.publish(event2); // different game, should not arrive
                    publisher.publish(event1); // correct game
                })
                .expectNext(event1)
                .verifyComplete();
    }

    @Test
    void publish_noSubscribers_doesNotThrow() {
        var publisher = new GameEventPublisherImpl();
        var event = new GameStartedEvent(1L, Instant.now());
        publisher.publish(event); // should not throw
    }
}
