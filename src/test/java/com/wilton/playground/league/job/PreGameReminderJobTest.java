package com.wilton.playground.league.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.league.competition.service.LeagueGameReminderService;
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

class PreGameReminderJobTest {

    private static final Instant NOW = Instant.parse("2026-05-05T21:00:00Z");

    @Mock
    private LeagueGameReminderService leagueGameReminderService;

    @Mock
    private JobExecutionContext jobExecutionContext;

    private PreGameReminderJob job;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        job = new PreGameReminderJob(leagueGameReminderService, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Nested
    @ExtendWith(OutputCaptureExtension.class)
    class Execute {

        @Test
        void remindsLeagueGames_continuingPastAFailure_whichIsLoggedWithoutItsMessage(CapturedOutput output) {
            when(leagueGameReminderService.findDueGameIds(NOW)).thenReturn(List.of(200L, 201L));
            when(leagueGameReminderService.remind(200L, NOW)).thenThrow(new IllegalArgumentException("Rec Center"));

            job.execute(jobExecutionContext);

            verify(leagueGameReminderService).remind(200L, NOW);
            verify(leagueGameReminderService).remind(201L, NOW);
            assertThat(output.getAll())
                    .contains("league game 200 failed; retrying next run\n" + IllegalArgumentException.class.getName()
                            + "\n\tat ")
                    .doesNotContain("Rec Center");
        }
    }
}
