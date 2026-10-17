package com.wilton.playground.league.job;

import com.wilton.playground.league.casual.service.GameSeriesService;
import com.wilton.playground.league.casual.service.StandingRsvpService;
import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Nightly: rolls the 14-day standing-RSVP window forward on every ACTIVE series (requirements §3.15).
 * One transaction per series ({@code sweepForSeries} takes the series lock); a failure is retried
 * next night.
 */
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
                log.warn("Standing-RSVP sweep of series {} failed; retrying next run", seriesId, e);
            }
        }
        log.info("Swept standing RSVPs for {} series", swept);
    }
}
