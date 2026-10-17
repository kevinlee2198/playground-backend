package com.wilton.playground.league.job;

import com.wilton.playground.league.competition.service.SeasonService;
import java.time.Clock;
import java.time.Instant;
import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Hourly: completes every ACTIVE season whose {@code endDate} has passed in its league's timezone
 * (requirements §3.5). Each season completes in its own transaction; a failure is retried next run.
 */
@DisallowConcurrentExecution
public class SeasonAutoTransitionJob implements Job {
    private static final Logger log = LoggerFactory.getLogger(SeasonAutoTransitionJob.class);

    private final SeasonService seasonService;
    private final Clock clock;

    @Autowired
    public SeasonAutoTransitionJob(SeasonService seasonService) {
        this(seasonService, Clock.systemUTC());
    }

    SeasonAutoTransitionJob(SeasonService seasonService, Clock clock) {
        this.seasonService = seasonService;
        this.clock = clock;
    }

    @Override
    public void execute(JobExecutionContext jobExecutionContext) {
        Instant now = clock.instant();
        int completed = 0;
        for (Long seasonId : seasonService.findSeasonIdsDueForCompletion(now)) {
            try {
                if (seasonService.autoCompleteSeason(seasonId, now)) {
                    completed++;
                }
            } catch (RuntimeException e) {
                log.warn("Auto-completing season {} failed; retrying next run", seasonId, e);
            }
        }
        if (completed > 0) {
            log.info("Auto-completed {} season(s)", completed);
        }
    }
}
