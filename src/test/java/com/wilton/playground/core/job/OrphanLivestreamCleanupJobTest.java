package com.wilton.playground.core.job;

import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.core.repository.GameMediaRepository;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.quartz.JobExecutionContext;

class OrphanLivestreamCleanupJobTest {

    private OrphanLivestreamCleanupJob job;

    @Mock
    private GameMediaRepository gameMediaRepository;

    @Mock
    private JobExecutionContext jobExecutionContext;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        job = new OrphanLivestreamCleanupJob(gameMediaRepository);
    }

    @Nested
    class Execute {

        @Test
        void callsTransitionStaleLivestreamsWithHeartbeatTimeout() throws Exception {
            when(gameMediaRepository.transitionStaleLivestreams(argThat(threshold -> {
                        Instant expected = Instant.now().minus(Duration.ofMinutes(3));
                        return threshold.isAfter(expected.minusSeconds(5))
                                && threshold.isBefore(expected.plusSeconds(5));
                    })))
                    .thenReturn(0);
            when(gameMediaRepository.transitionOldLivestreams(argThat(threshold -> true)))
                    .thenReturn(0);

            job.execute(jobExecutionContext);

            verify(gameMediaRepository).transitionStaleLivestreams(argThat(threshold -> {
                Instant expected = Instant.now().minus(Duration.ofMinutes(3));
                return threshold.isAfter(expected.minusSeconds(5)) && threshold.isBefore(expected.plusSeconds(5));
            }));
        }

        @Test
        void callsTransitionOldLivestreamsWithMaxDuration() throws Exception {
            when(gameMediaRepository.transitionStaleLivestreams(argThat(threshold -> true)))
                    .thenReturn(0);
            when(gameMediaRepository.transitionOldLivestreams(argThat(threshold -> {
                        Instant expected = Instant.now().minus(Duration.ofHours(4));
                        return threshold.isAfter(expected.minusSeconds(5))
                                && threshold.isBefore(expected.plusSeconds(5));
                    })))
                    .thenReturn(0);

            job.execute(jobExecutionContext);

            verify(gameMediaRepository).transitionOldLivestreams(argThat(threshold -> {
                Instant expected = Instant.now().minus(Duration.ofHours(4));
                return threshold.isAfter(expected.minusSeconds(5)) && threshold.isBefore(expected.plusSeconds(5));
            }));
        }

        @Test
        void doesNotThrowWhenTransitionsAreGreaterThanZero() throws Exception {
            when(gameMediaRepository.transitionStaleLivestreams(argThat(threshold -> true)))
                    .thenReturn(5);
            when(gameMediaRepository.transitionOldLivestreams(argThat(threshold -> true)))
                    .thenReturn(3);

            assertThatNoException().isThrownBy(() -> job.execute(jobExecutionContext));
        }

        @Test
        void doesNotThrowWhenTransitionsAreZero() throws Exception {
            when(gameMediaRepository.transitionStaleLivestreams(argThat(threshold -> true)))
                    .thenReturn(0);
            when(gameMediaRepository.transitionOldLivestreams(argThat(threshold -> true)))
                    .thenReturn(0);

            assertThatNoException().isThrownBy(() -> job.execute(jobExecutionContext));
        }
    }
}
