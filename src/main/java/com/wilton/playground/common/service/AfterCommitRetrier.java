package com.wilton.playground.common.service;

import com.wilton.playground.common.repository.AfterCommitWorkRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.modulith.events.EventPublication;
import org.springframework.modulith.events.FailedEventPublications;
import org.springframework.modulith.events.ResubmissionOptions;
import org.springframework.modulith.events.core.EventPublicationRegistry;
import org.springframework.modulith.events.core.TargetEventPublication;
import org.springframework.stereotype.Service;
import org.springframework.util.ClassUtils;

@Service
public class AfterCommitRetrier {

    static final int MAX_ATTEMPTS = 12;

    private static final Logger log = LoggerFactory.getLogger(AfterCommitRetrier.class);
    private static final Duration FIRST_WAIT = Duration.ofMinutes(1);
    private static final Duration CUT_OFF_AFTER = Duration.ofMinutes(10);

    private final EventPublicationRegistry registry;
    private final FailedEventPublications failedPublications;
    private final AfterCommitWorkRepository workRepository;
    private final Clock clock;
    private final Set<UUID> reportedAsGivenUp = ConcurrentHashMap.newKeySet();

    @Autowired
    public AfterCommitRetrier(
            EventPublicationRegistry registry,
            FailedEventPublications failedPublications,
            AfterCommitWorkRepository workRepository) {
        this(registry, failedPublications, workRepository, Clock.systemUTC());
    }

    AfterCommitRetrier(
            EventPublicationRegistry registry,
            FailedEventPublications failedPublications,
            AfterCommitWorkRepository workRepository,
            Clock clock) {
        this.registry = registry;
        this.failedPublications = failedPublications;
        this.workRepository = workRepository;
        this.clock = clock;
    }

    public void retry() {
        workRepository.findEventTypes().stream()
                .filter(eventType -> !ClassUtils.isPresent(eventType, getClass().getClassLoader()))
                .forEach(eventType -> workRepository.giveUpAll(eventType, MAX_ATTEMPTS));
        registry.markStalePublicationsFailed(_ -> CUT_OFF_AFTER);
        Instant now = clock.instant();
        // The library cuts the batch before it filters, so a smaller one could hold nothing but given-up publications.
        failedPublications.resubmit(ResubmissionOptions.defaults()
                .withBatchSize(Integer.MAX_VALUE)
                .withFilter(publication -> isDue(publication, now)));
    }

    private boolean isDue(EventPublication publication, Instant now) {
        int attempts = publication.getCompletionAttempts();
        if (attempts >= MAX_ATTEMPTS) {
            reportGivenUp(publication, attempts);
            return false;
        }
        Instant lastAttempt =
                Objects.requireNonNullElse(publication.getLastResubmissionDate(), publication.getPublicationDate());
        Duration wait = FIRST_WAIT.multipliedBy(1L << Math.max(0, attempts - 1));
        return !lastAttempt.plus(wait).isAfter(now) && canBeRead(publication);
    }

    private boolean canBeRead(EventPublication publication) {
        try {
            publication.getEvent();
            return true;
        } catch (RuntimeException e) {
            workRepository.giveUp(publication.getIdentifier(), MAX_ATTEMPTS);
            reportGivenUp(publication, MAX_ATTEMPTS);
            return false;
        }
    }

    private void reportGivenUp(EventPublication publication, int attempts) {
        if (reportedAsGivenUp.add(publication.getIdentifier())) {
            log.error(
                    "after_commit_work_given_up publication={} listener={} attempts={}",
                    publication.getIdentifier(),
                    ((TargetEventPublication) publication).getTargetIdentifier().getValue(),
                    attempts);
        }
    }
}
