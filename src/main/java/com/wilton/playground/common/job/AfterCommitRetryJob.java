package com.wilton.playground.common.job;

import com.wilton.playground.common.service.AfterCommitRetrier;
import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;
import org.springframework.beans.factory.annotation.Autowired;

@DisallowConcurrentExecution
public class AfterCommitRetryJob implements Job {

    private final AfterCommitRetrier afterCommitRetrier;

    @Autowired
    public AfterCommitRetryJob(AfterCommitRetrier afterCommitRetrier) {
        this.afterCommitRetrier = afterCommitRetrier;
    }

    @Override
    public void execute(JobExecutionContext jobExecutionContext) {
        afterCommitRetrier.retry();
    }
}
