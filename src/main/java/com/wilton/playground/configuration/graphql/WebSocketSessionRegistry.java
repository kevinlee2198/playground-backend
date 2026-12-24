package com.wilton.playground.configuration.graphql;

import java.io.IOException;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;

@Component
public class WebSocketSessionRegistry {
    private static final Logger log = LoggerFactory.getLogger(WebSocketSessionRegistry.class);

    public static final CloseStatus CLOSE_STATUS_FORBIDDEN = new CloseStatus(4403, "Forbidden");

    private final ConcurrentHashMap<String, WebSocketSession> sessions = new ConcurrentHashMap<>();

    public void registerSession(String sessionId, WebSocketSession session) {
        sessions.put(sessionId, session);
    }

    public void deregisterSession(String sessionId) {
        sessions.remove(sessionId);
    }

    public boolean closeSession(String sessionId, CloseStatus status) {
        WebSocketSession session = sessions.get(sessionId);
        if (session != null && session.isOpen()) {
            try {
                session.close(status);
                return true;
            } catch (IOException e) {
                log.warn("Failed to close WebSocket session {}: {}", sessionId, e.getMessage());
            }
        }
        return false;
    }
}
