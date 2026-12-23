package com.wilton.playground.core.job;

import com.wilton.playground.core.repository.GameMediaRepository;
import com.wilton.playground.core.service.GameEventPublisher;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@DisallowConcurrentExecution
public class OrphanLivestreamCleanupJob implements Job {
    private static final Logger log = LoggerFactory.getLogger(OrphanLivestreamCleanupJob.class);

    private static final Duration HEARTBEAT_TIMEOUT = Duration.ofMinutes(3);
    private static final Duration MAX_DURATION = Duration.ofHours(4);

    private final GameMediaRepository gameMediaRepository;
    private final GameEventPublisher gameEventPublisher;

    @Autowired
    public OrphanLivestreamCleanupJob(GameMediaRepository gameMediaRepository, GameEventPublisher gameEventPublisher) {
        this.gameMediaRepository = gameMediaRepository;
        this.gameEventPublisher = gameEventPublisher;
    }

    @Override
    @Transactional
    public void execute(JobExecutionContext jobExecutionContext) throws JobExecutionException {
        Instant now = Instant.now();

        List<Long> staleStreamGameIds = gameMediaRepository.transitionStaleLivestreams(now.minus(HEARTBEAT_TIMEOUT));
        if (!staleStreamGameIds.isEmpty()) {
            log.info("Transitioned {} stale livestreams (heartbeat timeout) to VIDEO", staleStreamGameIds.size());
            staleStreamGameIds.forEach(gameEventPublisher::pushGameUpdated);
        }

        List<Long> oldStreamGameIds = gameMediaRepository.transitionOldLivestreams(now.minus(MAX_DURATION));
        if (!oldStreamGameIds.isEmpty()) {
            log.info("Transitioned {} old livestreams (max duration exceeded) to VIDEO", oldStreamGameIds.size());
            oldStreamGameIds.forEach(gameEventPublisher::pushGameUpdated);
        }
    }
}
