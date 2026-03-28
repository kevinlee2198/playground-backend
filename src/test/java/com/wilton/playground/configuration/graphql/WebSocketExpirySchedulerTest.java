package com.wilton.playground.configuration.graphql;

import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.time.Instant;
import java.util.concurrent.ScheduledFuture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.web.socket.CloseStatus;

class WebSocketExpirySchedulerTest {

    private static final CloseStatus FORBIDDEN = WebSocketSessionRegistry.CLOSE_STATUS_FORBIDDEN;

    @Mock
    private TaskScheduler taskScheduler;

    @Mock
    private WebSocketSessionRegistry registry;

    private WebSocketExpiryScheduler expiryScheduler;

    @SuppressWarnings("unchecked")
    private final ScheduledFuture<Object> mockFuture = mock(ScheduledFuture.class);

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        expiryScheduler = new WebSocketExpiryScheduler(taskScheduler, registry);
    }

    @Nested
    class ScheduleExpiry {

        @Test
        void schedulesCloseAtExpiryInstant() {
            Instant expiry = Instant.now().plusSeconds(3600);
            doReturn(mockFuture).when(taskScheduler).schedule(any(Runnable.class), eq(expiry));

            expiryScheduler.scheduleExpiry("session-1", expiry);

            verify(taskScheduler).schedule(any(Runnable.class), eq(expiry));
        }

        @Test
        void scheduledRunnableClosesSessionAndSelfCleans() {
            Instant expiry = Instant.now().plusSeconds(3600);
            doReturn(mockFuture).when(taskScheduler).schedule(any(Runnable.class), eq(expiry));

            expiryScheduler.scheduleExpiry("session-1", expiry);

            ArgumentCaptor<Runnable> runnableCaptor = ArgumentCaptor.forClass(Runnable.class);
            verify(taskScheduler).schedule(runnableCaptor.capture(), eq(expiry));
            runnableCaptor.getValue().run();

            verify(registry).closeSession("session-1", FORBIDDEN);
            // After firing, cancel should be a no-op (future was self-cleaned)
            expiryScheduler.cancelExpiry("session-1");
            verify(mockFuture, never()).cancel(anyBoolean());
        }

        @Test
        void replacesExistingScheduleForSameSession() {
            Instant expiry1 = Instant.now().plusSeconds(3600);
            Instant expiry2 = Instant.now().plusSeconds(7200);

            @SuppressWarnings("unchecked")
            ScheduledFuture<Object> firstFuture = mock(ScheduledFuture.class);
            @SuppressWarnings("unchecked")
            ScheduledFuture<Object> secondFuture = mock(ScheduledFuture.class);

            doReturn(firstFuture).when(taskScheduler).schedule(any(Runnable.class), eq(expiry1));
            doReturn(secondFuture).when(taskScheduler).schedule(any(Runnable.class), eq(expiry2));

            expiryScheduler.scheduleExpiry("session-1", expiry1);
            expiryScheduler.scheduleExpiry("session-1", expiry2);

            verify(firstFuture).cancel(false);
        }

        @Test
        void scheduleExpiry_withAlreadyPastInstant_stillSchedules() {
            Instant pastExpiry = Instant.now().minusSeconds(60);
            doReturn(mockFuture).when(taskScheduler).schedule(any(Runnable.class), eq(pastExpiry));

            expiryScheduler.scheduleExpiry("session-1", pastExpiry);

            verify(taskScheduler).schedule(any(Runnable.class), eq(pastExpiry));
        }
    }

    @Nested
    class CancelExpiry {

        @Test
        void cancelsPendingFuture() {
            Instant expiry = Instant.now().plusSeconds(3600);
            doReturn(mockFuture).when(taskScheduler).schedule(any(Runnable.class), eq(expiry));

            expiryScheduler.scheduleExpiry("session-1", expiry);
            expiryScheduler.cancelExpiry("session-1");

            verify(mockFuture).cancel(false);
        }

        @Test
        void cancelNonExistentSession_noOp() {
            assertThatNoException().isThrownBy(() -> expiryScheduler.cancelExpiry("non-existent"));
        }
    }
}
