package com.wilton.playground.configuration;

import com.wilton.playground.core.job.OrphanLivestreamCleanupJob;
import com.wilton.playground.league.job.GameSeriesUpcomingNotificationJob;
import com.wilton.playground.league.job.InvitationExpirySweepJob;
import com.wilton.playground.league.job.PreGameReminderJob;
import com.wilton.playground.league.job.SeasonAutoTransitionJob;
import com.wilton.playground.league.job.StandingRsvpMaterializationJob;
import com.wilton.playground.resource.job.StaleResourceCleanupJob;
import com.wilton.playground.user.job.PublicAccountFollowRequestApprovalJob;
import java.util.TimeZone;
import org.quartz.CronScheduleBuilder;
import org.quartz.Job;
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

    @Bean
    public JobDetail seasonAutoTransitionJobDetail() {
        return durableJob(SeasonAutoTransitionJob.class, "seasonAutoTransitionJob");
    }

    @Bean
    public Trigger seasonAutoTransitionTrigger(JobDetail seasonAutoTransitionJobDetail) {
        return utcCronTrigger(seasonAutoTransitionJobDetail, "seasonAutoTransitionTrigger", "0 5 * * * ?");
    }

    @Bean
    public JobDetail invitationExpirySweepJobDetail() {
        return durableJob(InvitationExpirySweepJob.class, "invitationExpirySweepJob");
    }

    @Bean
    public Trigger invitationExpirySweepTrigger(JobDetail invitationExpirySweepJobDetail) {
        return utcCronTrigger(invitationExpirySweepJobDetail, "invitationExpirySweepTrigger", "0 10 * * * ?");
    }

    @Bean
    public JobDetail standingRsvpMaterializationJobDetail() {
        return durableJob(StandingRsvpMaterializationJob.class, "standingRsvpMaterializationJob");
    }

    @Bean
    public Trigger standingRsvpMaterializationTrigger(JobDetail standingRsvpMaterializationJobDetail) {
        return utcCronTrigger(
                standingRsvpMaterializationJobDetail, "standingRsvpMaterializationTrigger", "0 20 2 * * ?");
    }

    @Bean
    public JobDetail gameSeriesUpcomingNotificationJobDetail() {
        return durableJob(GameSeriesUpcomingNotificationJob.class, "gameSeriesUpcomingNotificationJob");
    }

    @Bean
    public Trigger gameSeriesUpcomingNotificationTrigger(JobDetail gameSeriesUpcomingNotificationJobDetail) {
        return utcCronTrigger(
                gameSeriesUpcomingNotificationJobDetail, "gameSeriesUpcomingNotificationTrigger", "0 15 * * * ?");
    }

    @Bean
    public JobDetail preGameReminderJobDetail() {
        return durableJob(PreGameReminderJob.class, "preGameReminderJob");
    }

    @Bean
    public Trigger preGameReminderTrigger(JobDetail preGameReminderJobDetail) {
        return utcCronTrigger(preGameReminderJobDetail, "preGameReminderTrigger", "0 0/15 * * * ?");
    }

    @Bean
    public JobDetail publicAccountFollowRequestApprovalJobDetail() {
        return durableJob(PublicAccountFollowRequestApprovalJob.class, "publicAccountFollowRequestApprovalJob");
    }

    @Bean
    public Trigger publicAccountFollowRequestApprovalTrigger(JobDetail publicAccountFollowRequestApprovalJobDetail) {
        return TriggerBuilder.newTrigger()
                .forJob(publicAccountFollowRequestApprovalJobDetail)
                .withIdentity("publicAccountFollowRequestApprovalTrigger")
                .withSchedule(SimpleScheduleBuilder.simpleSchedule()
                        .withIntervalInMinutes(5)
                        .repeatForever())
                .build();
    }

    private static JobDetail durableJob(Class<? extends Job> jobClass, String identity) {
        return JobBuilder.newJob(jobClass).withIdentity(identity).storeDurably().build();
    }

    private static Trigger utcCronTrigger(JobDetail jobDetail, String identity, String cron) {
        return TriggerBuilder.newTrigger()
                .forJob(jobDetail)
                .withIdentity(identity)
                .withSchedule(CronScheduleBuilder.cronSchedule(cron).inTimeZone(TimeZone.getTimeZone("UTC")))
                .build();
    }
}
