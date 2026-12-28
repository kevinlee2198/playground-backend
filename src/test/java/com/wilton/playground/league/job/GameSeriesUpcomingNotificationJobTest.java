package com.wilton.playground.league.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.league.casual.service.OccurrenceNotificationService;
import com.wilton.playground.league.casual.service.dto.OccurrenceNotificationUnit;
import com.wilton.playground.league.casual.service.dto.OccurrenceNotificationUnit.Materialized;
import com.wilton.playground.league.casual.service.dto.OccurrenceNotificationUnit.Unmaterialized;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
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

class GameSeriesUpcomingNotificationJobTest {

    private static final Instant NOW = Instant.parse("2026-05-04T23:15:00Z");

    @Mock
    private OccurrenceNotificationService occurrenceNotificationService;

    @Mock
    private JobExecutionContext jobExecutionContext;

    private GameSeriesUpcomingNotificationJob job;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        job = new GameSeriesUpcomingNotificationJob(occurrenceNotificationService, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Nested
    @ExtendWith(OutputCaptureExtension.class)
    class Execute {

        @Test
        void sendsEveryDueUnitWithTheSameInstant_continuingPastAFailure_whichIsLoggedWithoutItsMessage(
                CapturedOutput output) {
            OccurrenceNotificationUnit first = new Unmaterialized(300L, LocalDate.of(2026, 5, 5));
            OccurrenceNotificationUnit failing = new Materialized(900L);
            OccurrenceNotificationUnit last = new Unmaterialized(301L, LocalDate.of(2026, 5, 5));
            when(occurrenceNotificationService.findDueUpcoming(NOW)).thenReturn(List.of(first, failing, last));
            when(occurrenceNotificationService.sendUpcoming(failing, NOW))
                    .thenThrow(new IllegalStateException("Rec Center"));

            job.execute(jobExecutionContext);

            verify(occurrenceNotificationService).sendUpcoming(first, NOW);
            verify(occurrenceNotificationService).sendUpcoming(failing, NOW);
            verify(occurrenceNotificationService).sendUpcoming(last, NOW);
            assertThat(output.getAll())
                    .contains(failing + " failed; retrying next run\n" + IllegalStateException.class.getName()
                            + "\n\tat ")
                    .doesNotContain("Rec Center");
        }
    }
}
