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
    class RegisterAndDeregister {

        @Test
        void registerSession_storesSession() {
            WebSocketSession session = mock(WebSocketSession.class);
            registry.registerSession("session-1", session);

            assertThat(registry.getSessionCount()).isEqualTo(1);
        }

        @Test
        void deregisterSession_removesSession() {
            WebSocketSession session = mock(WebSocketSession.class);
            registry.registerSession("session-1", session);
            registry.deregisterSession("session-1");

            assertThat(registry.getSessionCount()).isZero();
        }

        @Test
        void deregisterSession_nonExistent_noOp() {
            registry.deregisterSession("non-existent");

            assertThat(registry.getSessionCount()).isZero();
        }
    }

    @Nested
    class AssociateUser {

        @Test
        void associateUser_mapsUserToSession() {
            WebSocketSession session = mock(WebSocketSession.class);
            registry.registerSession("session-1", session);
            registry.associateUser("session-1", "user-A");

            assertThat(registry.getSessionIdsForUser("user-A")).containsExactly("session-1");
        }

        @Test
        void associateUser_multipleSessionsSameUser() {
            WebSocketSession s1 = mock(WebSocketSession.class);
            WebSocketSession s2 = mock(WebSocketSession.class);
            registry.registerSession("session-1", s1);
            registry.registerSession("session-2", s2);
            registry.associateUser("session-1", "user-A");
            registry.associateUser("session-2", "user-A");

            assertThat(registry.getSessionIdsForUser("user-A")).containsExactlyInAnyOrder("session-1", "session-2");
        }

        @Test
        void deregisterSession_removesUserMapping() {
            WebSocketSession session = mock(WebSocketSession.class);
            registry.registerSession("session-1", session);
            registry.associateUser("session-1", "user-A");
            registry.deregisterSession("session-1");

            assertThat(registry.getSessionIdsForUser("user-A")).isEmpty();
        }

        @Test
        void deregisterSession_lastSession_reAssociationWorksCleanly() {
            WebSocketSession s1 = mock(WebSocketSession.class);
            registry.registerSession("session-1", s1);
            registry.associateUser("session-1", "user-A");
            registry.deregisterSession("session-1");

            WebSocketSession s2 = mock(WebSocketSession.class);
            registry.registerSession("session-2", s2);
            registry.associateUser("session-2", "user-A");

            assertThat(registry.getSessionIdsForUser("user-A")).containsExactly("session-2");
        }

        @Test
        void associateUser_sessionNeverRegistered_doesNotThrow() {
            assertThatNoException().isThrownBy(() -> registry.associateUser("phantom-session", "user-A"));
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

    @Nested
    class CloseAllForUser {

        @Test
        void closeAllForUser_closesAllSessionsForUser() throws IOException {
            WebSocketSession s1 = mock(WebSocketSession.class);
            WebSocketSession s2 = mock(WebSocketSession.class);
            when(s1.isOpen()).thenReturn(true);
            when(s2.isOpen()).thenReturn(true);

            registry.registerSession("session-1", s1);
            registry.registerSession("session-2", s2);
            registry.associateUser("session-1", "user-A");
            registry.associateUser("session-2", "user-A");

            CloseStatus status = FORBIDDEN;
            int closed = registry.closeAllForUser("user-A", status);

            assertThat(closed).isEqualTo(2);
            verify(s1).close(status);
            verify(s2).close(status);
        }

        @Test
        void closeAllForUser_unknownUser_returnsZero() {
            int closed = registry.closeAllForUser("unknown", FORBIDDEN);

            assertThat(closed).isZero();
        }

        @Test
        void closeAllForUser_skipsClosedSessions() throws IOException {
            WebSocketSession open = mock(WebSocketSession.class);
            WebSocketSession closed = mock(WebSocketSession.class);
            when(open.isOpen()).thenReturn(true);
            when(closed.isOpen()).thenReturn(false);

            registry.registerSession("s-open", open);
            registry.registerSession("s-closed", closed);
            registry.associateUser("s-open", "user-A");
            registry.associateUser("s-closed", "user-A");

            CloseStatus status = FORBIDDEN;
            int count = registry.closeAllForUser("user-A", status);

            assertThat(count).isEqualTo(1);
            verify(open).close(status);
            verify(closed, never()).close(any());
        }

        @Test
        void closeAllForUser_ioExceptionOnOneSession_continuesClosingOthers() throws IOException {
            WebSocketSession failing = mock(WebSocketSession.class);
            WebSocketSession succeeding = mock(WebSocketSession.class);
            when(failing.isOpen()).thenReturn(true);
            when(succeeding.isOpen()).thenReturn(true);
            doThrow(new IOException("network error")).when(failing).close(any());

            registry.registerSession("s-fail", failing);
            registry.registerSession("s-ok", succeeding);
            registry.associateUser("s-fail", "user-A");
            registry.associateUser("s-ok", "user-A");

            CloseStatus status = FORBIDDEN;
            int count = registry.closeAllForUser("user-A", status);

            assertThat(count).isEqualTo(1);
            verify(failing).close(status);
            verify(succeeding).close(status);
        }
    }
}
