package com.wilton.playground.league.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.league.competition.service.SeasonService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.quartz.JobExecutionContext;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

class SeasonAutoTransitionJobTest {

    private static final Instant NOW = Instant.parse("2026-12-01T08:05:00Z");

    @Mock
    private SeasonService seasonService;

    @Mock
    private JobExecutionContext jobExecutionContext;

    private SeasonAutoTransitionJob job;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        job = new SeasonAutoTransitionJob(seasonService, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Nested
    @ExtendWith(OutputCaptureExtension.class)
    class Execute {

        @Test
        void completesEveryDueSeason_continuingPastAFailure_whichIsLoggedWithoutItsMessage(CapturedOutput output) {
            when(seasonService.findSeasonIdsDueForCompletion(NOW)).thenReturn(List.of(1L, 2L, 3L));
            when(seasonService.autoCompleteSeason(2L, NOW)).thenThrow(new IllegalStateException("Rec Center"));

            job.execute(jobExecutionContext);

            verify(seasonService).autoCompleteSeason(1L, NOW);
            verify(seasonService).autoCompleteSeason(2L, NOW);
            verify(seasonService).autoCompleteSeason(3L, NOW);
            assertThat(output.getAll())
                    .contains(
                            "season 2 failed; retrying next run\n" + IllegalStateException.class.getName() + "\n\tat ")
                    .doesNotContain("Rec Center");
        }
    }
}
