package com.wilton.playground.league.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.league.casual.service.SeriesGames;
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
class SeriesGamesJobTest {

    @Mock
    private SeriesGames seriesGames;

    @Mock
    private JobExecutionContext jobExecutionContext;

    private SeriesGamesJob job;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        job = new SeriesGamesJob(seriesGames);
    }

    @Test
    void makesTheGamesOfEverySeries_continuingPastAFailure_whichIsLoggedWithoutItsMessage(CapturedOutput output) {
        when(seriesGames.findIdsOfRunningSeries()).thenReturn(List.of(1L, 2L, 3L));
        doThrow(new IllegalStateException("Rec Center")).when(seriesGames).makeAhead(2L);

        job.execute(jobExecutionContext);

        verify(seriesGames).makeAhead(1L);
        verify(seriesGames).makeAhead(3L);
        assertThat(output.getAll())
                .contains("series 2 failed; retrying next run\n" + IllegalStateException.class.getName() + "\n\tat ")
                .doesNotContain("Rec Center");
    }
}
