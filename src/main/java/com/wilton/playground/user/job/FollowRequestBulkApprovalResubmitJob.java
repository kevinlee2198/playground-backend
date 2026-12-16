package com.wilton.playground.user.job;

import com.wilton.playground.user.service.impl.dto.AcceptAllFollowRequestsEvent;
import java.time.Duration;
import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.modulith.events.FailedEventPublications;
import org.springframework.modulith.events.ResubmissionOptions;
import org.springframework.modulith.events.core.EventPublicationRegistry;

@DisallowConcurrentExecution
public class FollowRequestBulkApprovalResubmitJob implements Job {

    private static final Duration STALE_AFTER = Duration.ofMinutes(30);

    private final EventPublicationRegistry eventPublicationRegistry;
    private final FailedEventPublications failedEventPublications;

    @Autowired
    public FollowRequestBulkApprovalResubmitJob(
            EventPublicationRegistry eventPublicationRegistry, FailedEventPublications failedEventPublications) {
        this.eventPublicationRegistry = eventPublicationRegistry;
        this.failedEventPublications = failedEventPublications;
    }

    @Override
    public void execute(JobExecutionContext jobExecutionContext) {
        eventPublicationRegistry.markStalePublicationsFailed(status -> STALE_AFTER);
        failedEventPublications.resubmit(ResubmissionOptions.defaults()
                .withBatchSize(Integer.MAX_VALUE)
                .withFilter(publication -> publication.getEvent() instanceof AcceptAllFollowRequestsEvent));
    }
}
