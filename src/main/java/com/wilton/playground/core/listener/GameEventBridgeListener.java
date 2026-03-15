package com.wilton.playground.core.listener;

import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.dto.event.BoxScoreSavedEvent;
import com.wilton.playground.statistic.listener.dto.BasketballScoreChangeApplicationEvent;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
public class GameEventBridgeListener {
    private final GameEventPublisher gameEventPublisher;

    @Autowired
    public GameEventBridgeListener(GameEventPublisher gameEventPublisher) {
        this.gameEventPublisher = gameEventPublisher;
    }

    @EventListener
    public void onBasketballScoreChange(BasketballScoreChangeApplicationEvent event) {
        gameEventPublisher.publish(new BoxScoreSavedEvent(event.gameId(), Instant.now(), event.boxScoreIds()));
    }
}
