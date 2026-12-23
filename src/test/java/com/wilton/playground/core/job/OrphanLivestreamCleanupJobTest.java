package com.wilton.playground.core.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.core.repository.GameMediaRepository;
import com.wilton.playground.core.service.GameEventPublisher;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.quartz.JobExecutionContext;

class OrphanLivestreamCleanupJobTest {

    private OrphanLivestreamCleanupJob job;

    @Mock
    private GameMediaRepository gameMediaRepository;

    @Mock
    private GameEventPublisher gameEventPublisher;

    @Mock
    private JobExecutionContext jobExecutionContext;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        job = new OrphanLivestreamCleanupJob(gameMediaRepository, gameEventPublisher);
    }

    @Nested
    class Execute {

        @Test
        void endsStreamsWithoutAHeartbeatForThreeMinutes_andStreamsOlderThanFourHours() throws Exception {
            job.execute(jobExecutionContext);

            ArgumentCaptor<Instant> stale = ArgumentCaptor.forClass(Instant.class);
            verify(gameMediaRepository).transitionStaleLivestreams(stale.capture());
            assertThat(stale.getValue())
                    .isCloseTo(Instant.now().minus(Duration.ofMinutes(3)), within(5, ChronoUnit.SECONDS));
            ArgumentCaptor<Instant> old = ArgumentCaptor.forClass(Instant.class);
            verify(gameMediaRepository).transitionOldLivestreams(old.capture());
            assertThat(old.getValue())
                    .isCloseTo(Instant.now().minus(Duration.ofHours(4)), within(5, ChronoUnit.SECONDS));
        }

        @Test
        void pushesAGameUpdateForEachGameWhoseStreamEnded() throws Exception {
            when(gameMediaRepository.transitionStaleLivestreams(any())).thenReturn(List.of(1L, 2L));
            when(gameMediaRepository.transitionOldLivestreams(any())).thenReturn(List.of(3L));

            job.execute(jobExecutionContext);

            verify(gameEventPublisher).pushGameUpdated(1L);
            verify(gameEventPublisher).pushGameUpdated(2L);
            verify(gameEventPublisher).pushGameUpdated(3L);
        }

        @Test
        void pushesNothingWhenNoStreamEnded() throws Exception {
            job.execute(jobExecutionContext);

            verifyNoInteractions(gameEventPublisher);
        }
    }
}
