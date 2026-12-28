package com.wilton.playground.league.job;

import com.wilton.playground.league.casual.service.OccurrenceNotificationService;
import com.wilton.playground.league.casual.service.dto.OccurrenceNotificationUnit;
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

    private final OccurrenceNotificationService occurrenceNotificationService;
    private final LeagueGameReminderService leagueGameReminderService;
    private final Clock clock;

    @Autowired
    public PreGameReminderJob(
            OccurrenceNotificationService occurrenceNotificationService,
            LeagueGameReminderService leagueGameReminderService) {
        this(occurrenceNotificationService, leagueGameReminderService, Clock.systemUTC());
    }

    PreGameReminderJob(
            OccurrenceNotificationService occurrenceNotificationService,
            LeagueGameReminderService leagueGameReminderService,
            Clock clock) {
        this.occurrenceNotificationService = occurrenceNotificationService;
        this.leagueGameReminderService = leagueGameReminderService;
        this.clock = clock;
    }

    @Override
    public void execute(JobExecutionContext jobExecutionContext) {
        Instant now = clock.instant();
        int sent = 0;
        for (OccurrenceNotificationUnit unit : occurrenceNotificationService.findDueReminders(now)) {
            try {
                if (occurrenceNotificationService.sendReminder(unit, now)) {
                    sent++;
                }
            } catch (RuntimeException e) {
                log.warn(
                        "Pre-game reminder for {} failed with {}; retrying next run",
                        unit,
                        e.getClass().getName());
            }
        }
        for (Long gameId : leagueGameReminderService.findDueGameIds(now)) {
            try {
                if (leagueGameReminderService.remind(gameId, now)) {
                    sent++;
                }
            } catch (RuntimeException e) {
                log.warn(
                        "Pre-game reminder for league game {} failed with {}; retrying next run",
                        gameId,
                        e.getClass().getName());
            }
        }
        if (sent > 0) {
            log.info("Sent pre-game reminders for {} occurrence(s) and game(s)", sent);
        }
    }
}
