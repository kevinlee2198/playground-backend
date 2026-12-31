package com.wilton.playground.core.job;

import com.wilton.playground.common.logging.FailureLog;
import com.wilton.playground.core.service.GameReminders;
import java.time.Clock;
import java.time.Instant;
import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;

@DisallowConcurrentExecution
public class GameReminderJob implements Job {
    private static final Logger log = LoggerFactory.getLogger(GameReminderJob.class);

    private final GameReminders gameReminders;
    private final Clock clock;

    @Autowired
    public GameReminderJob(GameReminders gameReminders) {
        this(gameReminders, Clock.systemUTC());
    }

    GameReminderJob(GameReminders gameReminders, Clock clock) {
        this.gameReminders = gameReminders;
        this.clock = clock;
    }

    @Override
    public void execute(JobExecutionContext jobExecutionContext) {
        Instant now = clock.instant();
        int games = 0;
        for (Long gameId : gameReminders.findDueGameIds(now)) {
            try {
                if (gameReminders.askAndRemind(gameId, now)) {
                    games++;
                }
            } catch (RuntimeException e) {
                log.warn(
                        "Asking and reminding the people of game {} failed; retrying next run{}",
                        gameId,
                        FailureLog.traceOf(e));
            }
        }
        if (games > 0) {
            log.info("Asked or reminded the people of {} game(s)", games);
        }
    }
}
