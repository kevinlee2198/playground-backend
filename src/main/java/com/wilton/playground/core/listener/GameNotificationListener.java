package com.wilton.playground.core.listener;

import com.wilton.playground.core.listener.dto.GameFinishedEvent;
import com.wilton.playground.core.listener.dto.GameStartedEvent;
import com.wilton.playground.core.service.TeamInstanceService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

@Component
public class GameNotificationListener {
    private static final Logger log = LoggerFactory.getLogger(GameNotificationListener.class);

    @Async // Run in background thread so user doesn't wait
    @EventListener
    public void onGameStart(GameStartedEvent event) {
        // todo - let's move this to a factory method
        //
        // Safe to read from DB here because transaction is committed
        log.info("Game started: " + event.id());
    }

    @Async // Run in background thread so user doesn't wait
    @EventListener
    public void onGameEnd(GameFinishedEvent event) {
        // Safe to read from DB here because transaction is committed
        log.info("Game finished: " + event.id());
    }
}
