package com.wilton.playground.league.job;

import com.wilton.playground.common.logging.FailureLog;
import com.wilton.playground.league.casual.service.GameSeriesService;
import com.wilton.playground.league.casual.service.StandingRsvpService;
import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;

@DisallowConcurrentExecution
public class StandingRsvpMaterializationJob implements Job {
    private static final Logger log = LoggerFactory.getLogger(StandingRsvpMaterializationJob.class);

    private final GameSeriesService gameSeriesService;
    private final StandingRsvpService standingRsvpService;

    @Autowired
    public StandingRsvpMaterializationJob(
            GameSeriesService gameSeriesService, StandingRsvpService standingRsvpService) {
        this.gameSeriesService = gameSeriesService;
        this.standingRsvpService = standingRsvpService;
    }

    @Override
    public void execute(JobExecutionContext jobExecutionContext) {
        int swept = 0;
        for (Long seriesId : gameSeriesService.findActiveSeriesIds()) {
            try {
                standingRsvpService.sweepForSeries(seriesId);
                swept++;
            } catch (RuntimeException e) {
                log.warn(
                        "Standing-RSVP sweep of series {} failed; retrying next run{}",
                        seriesId,
                        FailureLog.traceOf(e));
            }
        }
        log.info("Swept standing RSVPs for {} series", swept);
    }
}
