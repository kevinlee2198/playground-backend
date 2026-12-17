package com.wilton.playground.user.job;

import com.wilton.playground.user.service.PendingFollowRequestApprover;
import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;
import org.springframework.beans.factory.annotation.Autowired;

@DisallowConcurrentExecution
public class PublicAccountFollowRequestApprovalJob implements Job {

    private final PendingFollowRequestApprover pendingFollowRequestApprover;

    @Autowired
    public PublicAccountFollowRequestApprovalJob(PendingFollowRequestApprover pendingFollowRequestApprover) {
        this.pendingFollowRequestApprover = pendingFollowRequestApprover;
    }

    @Override
    public void execute(JobExecutionContext jobExecutionContext) {
        pendingFollowRequestApprover.approveAllOnPublicAccounts();
    }
}
