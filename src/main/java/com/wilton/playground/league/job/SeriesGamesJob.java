package com.wilton.playground.league.job;

import com.wilton.playground.common.logging.FailureLog;
import com.wilton.playground.league.casual.service.SeriesGames;
import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;

@DisallowConcurrentExecution
public class SeriesGamesJob implements Job {

    private static final Logger log = LoggerFactory.getLogger(SeriesGamesJob.class);

    private final SeriesGames seriesGames;

    @Autowired
    public SeriesGamesJob(SeriesGames seriesGames) {
        this.seriesGames = seriesGames;
    }

    @Override
    public void execute(JobExecutionContext jobExecutionContext) {
        for (Long seriesId : seriesGames.findIdsOfRunningSeries()) {
            try {
                seriesGames.makeAhead(seriesId);
            } catch (RuntimeException e) {
                log.warn("Making the games of series {} failed; retrying next run{}", seriesId, FailureLog.traceOf(e));
            }
        }
    }
}
