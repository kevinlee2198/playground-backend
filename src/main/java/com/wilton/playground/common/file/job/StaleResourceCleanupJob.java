package com.wilton.playground.common.file.job;

import com.wilton.playground.common.file.service.ResourceService;
import com.wilton.playground.configuration.ResourceStorageProperties;
import com.wilton.playground.configuration.properties.PlaygroundConfigurationProperties;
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
    private final ResourceStorageProperties.S3 s3Properties;

    @Autowired
    public StaleResourceCleanupJob(
            ResourceService resourceService, PlaygroundConfigurationProperties configProperties) {
        this.resourceService = resourceService;
        this.s3Properties = configProperties.getStorage().getS3();
    }

    @Override
    public void execute(JobExecutionContext jobExecutionContext) throws JobExecutionException {
        Instant threshold =
                Instant.now().minus(s3Properties.getPresignDuration().multipliedBy(4));
        int deleted = resourceService.cleanupStaleResources(threshold);
        log.info("Cleaned up {} stale REQUESTED resources", deleted);
    }
}
