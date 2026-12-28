package com.wilton.playground.league.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.league.casual.service.OccurrenceNotificationService;
import com.wilton.playground.league.casual.service.dto.OccurrenceNotificationUnit;
import com.wilton.playground.league.casual.service.dto.OccurrenceNotificationUnit.Materialized;
import com.wilton.playground.league.casual.service.dto.OccurrenceNotificationUnit.Unmaterialized;
import com.wilton.playground.league.competition.service.LeagueGameReminderService;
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

class PreGameReminderJobTest {

    private static final Instant NOW = Instant.parse("2026-05-05T21:00:00Z");

    @Mock
    private OccurrenceNotificationService occurrenceNotificationService;

    @Mock
    private LeagueGameReminderService leagueGameReminderService;

    @Mock
    private JobExecutionContext jobExecutionContext;

    private PreGameReminderJob job;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        job = new PreGameReminderJob(
                occurrenceNotificationService, leagueGameReminderService, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Nested
    @ExtendWith(OutputCaptureExtension.class)
    class Execute {

        @Test
        void remindsGroupOccurrencesAndLeagueGames_continuingPastFailures_whichAreLoggedWithoutTheirMessages(
                CapturedOutput output) {
            OccurrenceNotificationUnit failing = new Unmaterialized(300L, LocalDate.of(2026, 5, 5));
            OccurrenceNotificationUnit materialized = new Materialized(900L);
            when(occurrenceNotificationService.findDueReminders(NOW)).thenReturn(List.of(failing, materialized));
            when(occurrenceNotificationService.sendReminder(failing, NOW))
                    .thenThrow(new IllegalStateException("Rec Center"));
            when(leagueGameReminderService.findDueGameIds(NOW)).thenReturn(List.of(200L, 201L));
            when(leagueGameReminderService.remind(200L, NOW)).thenThrow(new IllegalArgumentException("Rec Center"));

            job.execute(jobExecutionContext);

            verify(occurrenceNotificationService).sendReminder(materialized, NOW);
            verify(leagueGameReminderService).remind(200L, NOW);
            verify(leagueGameReminderService).remind(201L, NOW);
            assertThat(output.getAll())
                    .contains(failing + " failed; retrying next run\n" + IllegalStateException.class.getName()
                            + "\n\tat ")
                    .contains("league game 200 failed; retrying next run\n" + IllegalArgumentException.class.getName()
                            + "\n\tat ")
                    .doesNotContain("Rec Center");
        }
    }
}
