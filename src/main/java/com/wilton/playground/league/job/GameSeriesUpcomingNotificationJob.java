package com.wilton.playground.league.job;

import com.wilton.playground.league.casual.service.OccurrenceNotificationService;
import com.wilton.playground.league.casual.service.dto.OccurrenceNotificationUnit;
import java.time.Clock;
import java.time.Instant;
import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Hourly: #12 {@code GAME_SERIES_OCCURRENCE_UPCOMING} about a day before each occurrence. Each
 * occurrence is sent in its own transaction and claimed, so a failure is retried next run and a
 * re-run never sends twice.
 */
@DisallowConcurrentExecution
public class GameSeriesUpcomingNotificationJob implements Job {
    private static final Logger log = LoggerFactory.getLogger(GameSeriesUpcomingNotificationJob.class);

    private final OccurrenceNotificationService occurrenceNotificationService;
    private final Clock clock;

    @Autowired
    public GameSeriesUpcomingNotificationJob(OccurrenceNotificationService occurrenceNotificationService) {
        this(occurrenceNotificationService, Clock.systemUTC());
    }

    GameSeriesUpcomingNotificationJob(OccurrenceNotificationService occurrenceNotificationService, Clock clock) {
        this.occurrenceNotificationService = occurrenceNotificationService;
        this.clock = clock;
    }

    @Override
    public void execute(JobExecutionContext jobExecutionContext) {
        Instant now = clock.instant();
        int sent = 0;
        for (OccurrenceNotificationUnit unit : occurrenceNotificationService.findDueUpcoming(now)) {
            try {
                if (occurrenceNotificationService.sendUpcoming(unit, now)) {
                    sent++;
                }
            } catch (RuntimeException e) {
                log.warn("Upcoming notification for {} failed; retrying next run", unit, e);
            }
        }
        if (sent > 0) {
            log.info("Sent upcoming notifications for {} occurrence(s)", sent);
        }
    }
}
