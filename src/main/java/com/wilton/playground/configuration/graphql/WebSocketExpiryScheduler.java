package com.wilton.playground.configuration.graphql;

import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;

@Component
public class WebSocketExpiryScheduler {
    private static final Logger log = LoggerFactory.getLogger(WebSocketExpiryScheduler.class);
    private static final CloseStatus FORBIDDEN = new CloseStatus(4403, "Forbidden");

    private final TaskScheduler taskScheduler;
    private final WebSocketSessionRegistry registry;
    private final ConcurrentHashMap<String, ScheduledFuture<?>> futures = new ConcurrentHashMap<>();

    @Autowired
    public WebSocketExpiryScheduler(
            @Qualifier("webSocketExpiryTaskScheduler") TaskScheduler taskScheduler, WebSocketSessionRegistry registry) {
        this.taskScheduler = taskScheduler;
        this.registry = registry;
    }

    public void scheduleExpiry(String sessionId, Instant expiry) {
        ScheduledFuture<?> newFuture = taskScheduler.schedule(
                () -> {
                    futures.remove(sessionId);
                    log.info("JWT expired for WebSocket session {}, closing with 4403", sessionId);
                    registry.closeSession(sessionId, FORBIDDEN);
                },
                expiry);

        ScheduledFuture<?> oldFuture = futures.put(sessionId, newFuture);
        if (oldFuture != null) {
            oldFuture.cancel(false);
        }
    }

    public void cancelExpiry(String sessionId) {
        futures.computeIfPresent(sessionId, (_, future) -> {
            future.cancel(false);
            return null;
        });
    }
}
