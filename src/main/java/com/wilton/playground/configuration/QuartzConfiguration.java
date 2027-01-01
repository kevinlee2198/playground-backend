package com.wilton.playground.configuration;

import com.wilton.playground.common.job.AfterCommitRetryJob;
import com.wilton.playground.core.job.GameReminderJob;
import com.wilton.playground.league.job.SeasonAutoTransitionJob;
import com.wilton.playground.league.job.SeriesGamesJob;
import com.wilton.playground.league.job.UnansweredScoreJob;
import com.wilton.playground.resource.job.StaleResourceCleanupJob;
import com.wilton.playground.user.job.PublicAccountFollowRequestApprovalJob;
import com.wilton.playground.user.job.SignInRemovalJob;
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
class QuartzConfiguration {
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
    public JobDetail seasonAutoTransitionJobDetail() {
        return durableJob(SeasonAutoTransitionJob.class, "seasonAutoTransitionJob");
    }

    @Bean
    public Trigger seasonAutoTransitionTrigger(JobDetail seasonAutoTransitionJobDetail) {
        return utcCronTrigger(seasonAutoTransitionJobDetail, "seasonAutoTransitionTrigger", "0 5 * * * ?");
    }

    @Bean
    public JobDetail unansweredScoreJobDetail() {
        return durableJob(UnansweredScoreJob.class, "unansweredScoreJob");
    }

    @Bean
    public Trigger unansweredScoreTrigger(JobDetail unansweredScoreJobDetail) {
        return utcCronTrigger(unansweredScoreJobDetail, "unansweredScoreTrigger", "0 10 * * * ?");
    }

    @Bean
    public JobDetail seriesGamesJobDetail() {
        return durableJob(SeriesGamesJob.class, "seriesGamesJob");
    }

    @Bean
    public Trigger seriesGamesTrigger(JobDetail seriesGamesJobDetail) {
        return utcCronTrigger(seriesGamesJobDetail, "seriesGamesTrigger", "0 20 2 * * ?");
    }

    @Bean
    public JobDetail gameReminderJobDetail() {
        return durableJob(GameReminderJob.class, "gameReminderJob");
    }

    @Bean
    public Trigger gameReminderTrigger(JobDetail gameReminderJobDetail) {
        return utcCronTrigger(gameReminderJobDetail, "gameReminderTrigger", "0 0/15 * * * ?");
    }

    @Bean
    public JobDetail publicAccountFollowRequestApprovalJobDetail() {
        return durableJob(PublicAccountFollowRequestApprovalJob.class, "publicAccountFollowRequestApprovalJob");
    }

    @Bean
    public Trigger publicAccountFollowRequestApprovalTrigger(JobDetail publicAccountFollowRequestApprovalJobDetail) {
        return fiveMinuteTrigger(
                publicAccountFollowRequestApprovalJobDetail, "publicAccountFollowRequestApprovalTrigger");
    }

    @Bean
    public JobDetail afterCommitRetryJobDetail() {
        return durableJob(AfterCommitRetryJob.class, "afterCommitRetryJob");
    }

    @Bean
    public Trigger afterCommitRetryTrigger(JobDetail afterCommitRetryJobDetail) {
        return fiveMinuteTrigger(afterCommitRetryJobDetail, "afterCommitRetryTrigger");
    }

    @Bean
    public JobDetail signInRemovalJobDetail() {
        return durableJob(SignInRemovalJob.class, "signInRemovalJob");
    }

    @Bean
    public Trigger signInRemovalTrigger(JobDetail signInRemovalJobDetail) {
        return fiveMinuteTrigger(signInRemovalJobDetail, "signInRemovalTrigger");
    }

    private static Trigger fiveMinuteTrigger(JobDetail jobDetail, String identity) {
        return TriggerBuilder.newTrigger()
                .forJob(jobDetail)
                .withIdentity(identity)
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
