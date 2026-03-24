package com.wilton.playground.core.job;

import com.wilton.playground.core.repository.GameMediaRepository;
import java.time.Duration;
import java.time.Instant;
import org.quartz.Job;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class OrphanLivestreamCleanupJob implements Job {
    private static final Logger log = LoggerFactory.getLogger(OrphanLivestreamCleanupJob.class);

    private static final Duration HEARTBEAT_TIMEOUT = Duration.ofMinutes(3);
    private static final Duration MAX_DURATION = Duration.ofHours(4);

    private final GameMediaRepository gameMediaRepository;

    @Autowired
    public OrphanLivestreamCleanupJob(GameMediaRepository gameMediaRepository) {
        this.gameMediaRepository = gameMediaRepository;
    }

    @Override
    @Transactional
    public void execute(JobExecutionContext jobExecutionContext) throws JobExecutionException {
        Instant now = Instant.now();

        int staleTransitions = gameMediaRepository.transitionStaleLivestreams(now.minus(HEARTBEAT_TIMEOUT));
        if (staleTransitions > 0) {
            log.info("Transitioned {} stale livestreams (heartbeat timeout) to VIDEO", staleTransitions);
        }

        int oldTransitions = gameMediaRepository.transitionOldLivestreams(now.minus(MAX_DURATION));
        if (oldTransitions > 0) {
            log.info("Transitioned {} old livestreams (max duration exceeded) to VIDEO", oldTransitions);
        }
    }
}
