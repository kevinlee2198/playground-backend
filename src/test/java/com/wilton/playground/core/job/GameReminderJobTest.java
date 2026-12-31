package com.wilton.playground.core.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.core.service.GameReminders;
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
class GameReminderJobTest {

    private static final Instant NOW = Instant.parse("2026-05-05T21:00:00Z");

    @Mock
    private GameReminders gameReminders;

    @Mock
    private JobExecutionContext jobExecutionContext;

    private GameReminderJob job;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        job = new GameReminderJob(gameReminders, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void goesOnAfterAFailure_whichIsLoggedWithoutItsMessage(CapturedOutput output) {
        when(gameReminders.findDueGameIds(NOW)).thenReturn(List.of(200L, 201L));
        when(gameReminders.askAndRemind(200L, NOW)).thenThrow(new IllegalArgumentException("Rec Center"));
        when(gameReminders.askAndRemind(201L, NOW)).thenReturn(true);

        job.execute(jobExecutionContext);

        verify(gameReminders).askAndRemind(201L, NOW);
        assertThat(output.getAll())
                .contains("game 200 failed; retrying next run\n" + IllegalArgumentException.class.getName() + "\n\tat ")
                .contains("the people of 1 game(s)")
                .doesNotContain("Rec Center");
    }
}
