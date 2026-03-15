package com.wilton.playground.core.service;

import com.wilton.playground.core.service.dto.event.GameSubscriptionEvent;
import reactor.core.publisher.Flux;

public interface GameEventPublisher {
    Flux<GameSubscriptionEvent> subscribe(Long gameId);

    void publish(GameSubscriptionEvent event);
}
