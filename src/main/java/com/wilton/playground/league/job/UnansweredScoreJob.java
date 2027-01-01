package com.wilton.playground.league.job;

import com.wilton.playground.common.logging.FailureLog;
import com.wilton.playground.core.service.GameResults;
import com.wilton.playground.league.competition.service.SeasonService;
import java.time.Clock;
import java.time.Instant;
import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;

@DisallowConcurrentExecution
public class UnansweredScoreJob implements Job {
    private static final Logger log = LoggerFactory.getLogger(UnansweredScoreJob.class);

    private final SeasonService seasonService;
    private final GameResults gameResults;
    private final Clock clock;

    @Autowired
    public UnansweredScoreJob(SeasonService seasonService, GameResults gameResults) {
        this(seasonService, gameResults, Clock.systemUTC());
    }

    UnansweredScoreJob(SeasonService seasonService, GameResults gameResults, Clock clock) {
        this.seasonService = seasonService;
        this.gameResults = gameResults;
        this.clock = clock;
    }

    @Override
    public void execute(JobExecutionContext jobExecutionContext) {
        Instant now = clock.instant();
        int confirmed = 0;
        for (Long gameId : seasonService.findGameIdsWithAnUnansweredScore(now)) {
            try {
                if (gameResults.confirmUnanswered(gameId, now)) {
                    confirmed++;
                }
            } catch (RuntimeException e) {
                log.warn(
                        "Confirming the unanswered score of game {} failed; retrying next run{}",
                        gameId,
                        FailureLog.traceOf(e));
            }
        }
        if (confirmed > 0) {
            log.info("Confirmed the unanswered score of {} game(s)", confirmed);
        }
    }
}
