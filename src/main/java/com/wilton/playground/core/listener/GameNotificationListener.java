package com.wilton.playground.core.listener;

import com.wilton.playground.core.service.dto.GameFinishedEvent;
import com.wilton.playground.core.service.dto.GameStartedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

@Component
public class GameNotificationListener {
    private static final Logger log = LoggerFactory.getLogger(GameNotificationListener.class);

    @Async // Run in background thread so user doesn't wait
    @EventListener // Standard listener is fine now!
    public void onGameStart(GameStartedEvent event) {
        // Safe to read from DB here because transaction is committed
        log.info("Game started: " + event.id());
    }

    @Async // Run in background thread so user doesn't wait
    @EventListener // Standard listener is fine now!
    public void onGameEnd(GameFinishedEvent event) {
        // Safe to read from DB here because transaction is committed
        log.info("Game finished: " + event.id());
    }
}
