package com.wilton.playground.configuration.graphql;

import java.io.IOException;
import java.util.Collections;
import java.util.Set;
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
    private final ConcurrentHashMap<String, Set<String>> userSessions = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, String> sessionToUser = new ConcurrentHashMap<>();

    public void registerSession(String sessionId, WebSocketSession session) {
        sessions.put(sessionId, session);
    }

    public void associateUser(String sessionId, String userId) {
        sessionToUser.put(sessionId, userId);
        userSessions.computeIfAbsent(userId, _ -> ConcurrentHashMap.newKeySet()).add(sessionId);
        log.debug("Associated WebSocket session {} with user {}", sessionId, userId);
    }

    public void deregisterSession(String sessionId) {
        sessions.remove(sessionId);
        String userId = sessionToUser.remove(sessionId);
        if (userId != null) {
            log.debug("Deregistered WebSocket session {} for user {}", sessionId, userId);
            userSessions.compute(userId, (_, sessionIds) -> {
                if (sessionIds == null) {
                    return null;
                }
                sessionIds.remove(sessionId);
                return sessionIds.isEmpty() ? null : sessionIds;
            });
        }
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

    public int closeAllForUser(String userId, CloseStatus status) {
        Set<String> sessionIds = getSessionIdsForUser(userId);
        int closed = 0;
        for (String sessionId : sessionIds) {
            if (closeSession(sessionId, status)) {
                closed++;
            }
        }
        if (!sessionIds.isEmpty()) {
            log.warn("Closed {} of {} sessions for user {}", closed, sessionIds.size(), userId);
        }
        return closed;
    }

    public Set<String> getSessionIdsForUser(String userId) {
        return Set.copyOf(userSessions.getOrDefault(userId, Collections.emptySet()));
    }

    public int getSessionCount() {
        return sessions.size();
    }
}
