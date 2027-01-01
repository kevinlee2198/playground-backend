package com.wilton.playground.league.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.core.service.GameResults;
import com.wilton.playground.league.competition.service.SeasonService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.quartz.JobExecutionContext;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class UnansweredScoreJobTest {

    private static final Instant NOW = Instant.parse("2026-05-05T21:10:00Z");

    @Mock
    private SeasonService seasonService;

    @Mock
    private GameResults gameResults;

    @Mock
    private JobExecutionContext jobExecutionContext;

    private UnansweredScoreJob job;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        job = new UnansweredScoreJob(seasonService, gameResults, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void goesOnAfterAFailure_whichIsLoggedWithoutItsMessage(CapturedOutput output) {
        when(seasonService.findGameIdsWithAnUnansweredScore(NOW)).thenReturn(List.of(200L, 201L));
        when(gameResults.confirmUnanswered(200L, NOW)).thenThrow(new IllegalStateException("Rec Center"));
        when(gameResults.confirmUnanswered(201L, NOW)).thenReturn(true);

        job.execute(jobExecutionContext);

        verify(gameResults).confirmUnanswered(201L, NOW);
        assertThat(output.getAll())
                .contains("game 200 failed; retrying next run\n" + IllegalStateException.class.getName() + "\n\tat ")
                .contains("score of 1 game(s)")
                .doesNotContain("Rec Center");
    }
}
