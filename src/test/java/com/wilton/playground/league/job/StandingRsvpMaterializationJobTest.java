package com.wilton.playground.league.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.league.casual.service.GameSeriesService;
import com.wilton.playground.league.casual.service.StandingRsvpService;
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

class StandingRsvpMaterializationJobTest {

    @Mock
    private GameSeriesService gameSeriesService;

    @Mock
    private StandingRsvpService standingRsvpService;

    @Mock
    private JobExecutionContext jobExecutionContext;

    private StandingRsvpMaterializationJob job;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        job = new StandingRsvpMaterializationJob(gameSeriesService, standingRsvpService);
    }

    @Nested
    @ExtendWith(OutputCaptureExtension.class)
    class Execute {

        @Test
        void sweepsEveryActiveSeries_continuingPastAFailure_whichIsLoggedWithoutItsMessage(CapturedOutput output) {
            when(gameSeriesService.findActiveSeriesIds()).thenReturn(List.of(1L, 2L, 3L));
            doThrow(new IllegalStateException("lock timeout"))
                    .when(standingRsvpService)
                    .sweepForSeries(2L);

            job.execute(jobExecutionContext);

            verify(standingRsvpService).sweepForSeries(1L);
            verify(standingRsvpService).sweepForSeries(2L);
            verify(standingRsvpService).sweepForSeries(3L);
            assertThat(output.getAll())
                    .contains("sweep of series 2 failed; retrying next run\n" + IllegalStateException.class.getName()
                            + "\n\tat ")
                    .doesNotContain("lock timeout");
        }
    }
}
