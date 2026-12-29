package com.wilton.playground.user.job;

import com.wilton.playground.user.service.SignInRemover;
import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;
import org.springframework.beans.factory.annotation.Autowired;

@DisallowConcurrentExecution
public class SignInRemovalJob implements Job {

    private final SignInRemover signInRemover;

    @Autowired
    public SignInRemovalJob(SignInRemover signInRemover) {
        this.signInRemover = signInRemover;
    }

    @Override
    public void execute(JobExecutionContext jobExecutionContext) {
        signInRemover.removeAll();
    }
}
