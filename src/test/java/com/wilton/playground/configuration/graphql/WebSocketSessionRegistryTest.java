package com.wilton.playground.configuration.graphql;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;

class WebSocketSessionRegistryTest {

    private static final CloseStatus FORBIDDEN = WebSocketSessionRegistry.CLOSE_STATUS_FORBIDDEN;

    private WebSocketSessionRegistry registry;

    @BeforeEach
    void setUp() {
        registry = new WebSocketSessionRegistry();
    }

    @Nested
    class Deregister {

        @Test
        void deregisterSession_sessionCanNoLongerBeClosed() throws IOException {
            WebSocketSession session = mock(WebSocketSession.class);
            when(session.isOpen()).thenReturn(true);
            registry.registerSession("session-1", session);
            registry.deregisterSession("session-1");

            assertThat(registry.closeSession("session-1", FORBIDDEN)).isFalse();
            verify(session, never()).close(any());
        }

        @Test
        void deregisterSession_nonExistent_noOp() {
            assertThatNoException().isThrownBy(() -> registry.deregisterSession("non-existent"));
        }
    }

    @Nested
    class CloseSession {

        @Test
        void closeSession_closesOpenSession() throws IOException {
            WebSocketSession session = mock(WebSocketSession.class);
            when(session.isOpen()).thenReturn(true);
            registry.registerSession("session-1", session);

            assertThat(registry.closeSession("session-1", FORBIDDEN)).isTrue();
            verify(session).close(FORBIDDEN);
        }

        @Test
        void closeSession_skipsAlreadyClosedSession() throws IOException {
            WebSocketSession session = mock(WebSocketSession.class);
            when(session.isOpen()).thenReturn(false);
            registry.registerSession("session-1", session);

            assertThat(registry.closeSession("session-1", FORBIDDEN)).isFalse();
            verify(session, never()).close(any());
        }

        @Test
        void closeSession_nonExistentSession_returnsFalse() {
            assertThat(registry.closeSession("non-existent", FORBIDDEN)).isFalse();
        }

        @Test
        void closeSession_ioExceptionOnClose_returnsFalse() throws IOException {
            WebSocketSession session = mock(WebSocketSession.class);
            when(session.isOpen()).thenReturn(true);
            doThrow(new IOException("network error")).when(session).close(any());
            registry.registerSession("session-1", session);

            assertThat(registry.closeSession("session-1", FORBIDDEN)).isFalse();
        }
    }
}
