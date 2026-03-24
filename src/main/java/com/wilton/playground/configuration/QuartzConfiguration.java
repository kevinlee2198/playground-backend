package com.wilton.playground.configuration;

import com.wilton.playground.common.file.job.StaleResourceCleanupJob;
import com.wilton.playground.core.job.OrphanLivestreamCleanupJob;
import org.quartz.CronScheduleBuilder;
import org.quartz.JobBuilder;
import org.quartz.JobDetail;
import org.quartz.SimpleScheduleBuilder;
import org.quartz.Trigger;
import org.quartz.TriggerBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class QuartzConfiguration {
    @Bean
    public JobDetail staleCleanupJobDetail() {
        return JobBuilder.newJob(StaleResourceCleanupJob.class)
                .withIdentity("staleCleanupJob")
                .storeDurably()
                .build();
    }

    @Bean
    public Trigger staleCleanupTrigger(JobDetail staleCleanupJobDetail) {
        return TriggerBuilder.newTrigger()
                .forJob(staleCleanupJobDetail)
                .withIdentity("staleCleanupTrigger")
                .withSchedule(CronScheduleBuilder.cronSchedule("0 0 2 * * ?"))
                .build();
    }

    @Bean
    public JobDetail orphanLivestreamCleanupJobDetail() {
        return JobBuilder.newJob(OrphanLivestreamCleanupJob.class)
                .withIdentity("orphanLivestreamCleanupJob")
                .storeDurably()
                .build();
    }

    @Bean
    public Trigger orphanLivestreamCleanupTrigger(JobDetail orphanLivestreamCleanupJobDetail) {
        return TriggerBuilder.newTrigger()
                .forJob(orphanLivestreamCleanupJobDetail)
                .withIdentity("orphanLivestreamCleanupTrigger")
                .withSchedule(SimpleScheduleBuilder.simpleSchedule()
                        .withIntervalInSeconds(60)
                        .repeatForever())
                .build();
    }
}
