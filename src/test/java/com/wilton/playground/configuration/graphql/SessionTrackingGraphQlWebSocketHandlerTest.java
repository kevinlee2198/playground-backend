package com.wilton.playground.configuration.graphql;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.graphql.server.WebGraphQlHandler;
import org.springframework.graphql.server.WebSocketGraphQlInterceptor;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;

class SessionTrackingGraphQlWebSocketHandlerTest {

    @Mock
    private WebSocketSessionRegistry registry;

    @Mock
    private WebGraphQlHandler webGraphQlHandler;

    @SuppressWarnings("unchecked")
    @Mock
    private HttpMessageConverter<Object> jsonConverter;

    private SessionTrackingGraphQlWebSocketHandler handler;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        when(webGraphQlHandler.getWebSocketInterceptor()).thenReturn(mock(WebSocketGraphQlInterceptor.class));
        when(jsonConverter.canRead(Map.class, MediaType.APPLICATION_JSON)).thenReturn(true);
        handler = new SessionTrackingGraphQlWebSocketHandler(
                webGraphQlHandler, jsonConverter, Duration.ofSeconds(60), null, registry);
    }

    @Nested
    class AfterConnectionEstablished {

        @Test
        void registersSession() {
            WebSocketSession session = mock(WebSocketSession.class);
            when(session.getId()).thenReturn("session-1");
            when(session.getAcceptedProtocol()).thenReturn("graphql-transport-ws");
            when(session.isOpen()).thenReturn(true);
            when(session.getTextMessageSizeLimit()).thenReturn(64 * 1024);
            when(session.getAttributes()).thenReturn(new HashMap<>());

            try {
                handler.afterConnectionEstablished(session);
            } catch (Exception e) {
                // Super may throw due to incomplete mock setup — that's OK,
                // we only need to verify registry was called before super
            }

            verify(registry).registerSession("session-1", session);
        }
    }

    @Nested
    class AfterConnectionClosed {

        @Test
        void deregistersSession() {
            WebSocketSession session = mock(WebSocketSession.class);
            when(session.getId()).thenReturn("session-1");

            try {
                handler.afterConnectionClosed(session, CloseStatus.NORMAL);
            } catch (Exception e) {
                // Super may throw due to incomplete mock setup — that's OK
            }

            verify(registry).deregisterSession("session-1");
        }
    }
}
