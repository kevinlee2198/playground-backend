package com.wilton.playground.configuration;

import com.wilton.playground.common.file.job.StaleResourceCleanupJob;
import org.quartz.CronScheduleBuilder;
import org.quartz.JobBuilder;
import org.quartz.JobDetail;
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
}
