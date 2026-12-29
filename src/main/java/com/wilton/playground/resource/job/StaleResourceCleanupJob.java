package com.wilton.playground.resource.job;

import com.wilton.playground.configuration.ResourceStorageProperties;
import com.wilton.playground.configuration.properties.PlaygroundConfigurationProperties;
import com.wilton.playground.resource.service.ResourceService;
import java.time.Instant;
import org.quartz.Job;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;

public class StaleResourceCleanupJob implements Job {
    private static final Logger log = LoggerFactory.getLogger(StaleResourceCleanupJob.class);

    private final ResourceService resourceService;
    private final ResourceStorageProperties storageProperties;

    @Autowired
    public StaleResourceCleanupJob(
            ResourceService resourceService, PlaygroundConfigurationProperties configProperties) {
        this.resourceService = resourceService;
        this.storageProperties = configProperties.getStorage();
    }

    @Override
    public void execute(JobExecutionContext jobExecutionContext) throws JobExecutionException {
        Instant now = Instant.now();
        // Videos first: the other clean-up asks storage and fails with it, and the videos would wait another night.
        int forgottenVideos = resourceService.forgetRemovedVideoUploads(now.minus(
                storageProperties.getVideoUpload().getAddressLifetime().multipliedBy(4)));
        log.info("Forgot {} removed video uploads", forgottenVideos);
        int removedVideos = resourceService.removeUnfinishedVideoUploads(
                now.minus(storageProperties.getVideoUpload().getUnfinishedLifetime()));
        log.info("Removed {} unfinished video uploads", removedVideos);
        int deleted = resourceService.cleanupStaleResources(
                now.minus(storageProperties.getS3().getPresignDuration().multipliedBy(4)));
        log.info("Cleaned up {} stale REQUESTED resources", deleted);
    }
}
