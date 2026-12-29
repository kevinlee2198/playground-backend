package com.wilton.playground.league.job;

import com.wilton.playground.common.logging.FailureLog;
import com.wilton.playground.league.competition.service.LeagueGameReminderService;
import java.time.Clock;
import java.time.Instant;
import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;

@DisallowConcurrentExecution
public class PreGameReminderJob implements Job {
    private static final Logger log = LoggerFactory.getLogger(PreGameReminderJob.class);

    private final LeagueGameReminderService leagueGameReminderService;
    private final Clock clock;

    @Autowired
    public PreGameReminderJob(LeagueGameReminderService leagueGameReminderService) {
        this(leagueGameReminderService, Clock.systemUTC());
    }

    PreGameReminderJob(LeagueGameReminderService leagueGameReminderService, Clock clock) {
        this.leagueGameReminderService = leagueGameReminderService;
        this.clock = clock;
    }

    @Override
    public void execute(JobExecutionContext jobExecutionContext) {
        Instant now = clock.instant();
        int sent = 0;
        for (Long gameId : leagueGameReminderService.findDueGameIds(now)) {
            try {
                if (leagueGameReminderService.remind(gameId, now)) {
                    sent++;
                }
            } catch (RuntimeException e) {
                log.warn(
                        "Pre-game reminder for league game {} failed; retrying next run{}",
                        gameId,
                        FailureLog.traceOf(e));
            }
        }
        if (sent > 0) {
            log.info("Sent pre-game reminders for {} game(s)", sent);
        }
    }
}
