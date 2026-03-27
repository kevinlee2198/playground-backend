package com.wilton.playground.configuration.graphql;

import java.time.Duration;
import org.jspecify.annotations.Nullable;
import org.springframework.graphql.server.WebGraphQlHandler;
import org.springframework.graphql.server.webmvc.GraphQlWebSocketHandler;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;

public class SessionTrackingGraphQlWebSocketHandler extends GraphQlWebSocketHandler {

    private final WebSocketSessionRegistry registry;

    public SessionTrackingGraphQlWebSocketHandler(
            WebGraphQlHandler graphQlHandler,
            HttpMessageConverter<Object> converter,
            Duration connectionInitTimeout,
            @Nullable Duration keepAliveDuration,
            WebSocketSessionRegistry registry) {
        super(graphQlHandler, converter, connectionInitTimeout, keepAliveDuration);
        this.registry = registry;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        registry.registerSession(session.getId(), session);
        super.afterConnectionEstablished(session);
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus closeStatus) {
        registry.deregisterSession(session.getId());
        super.afterConnectionClosed(session, closeStatus);
    }
}
