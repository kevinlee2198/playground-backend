package com.wilton.playground.league.job;

import com.wilton.playground.league.shared.service.InvitationService;
import java.time.Clock;
import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Hourly: persists {@code EXPIRED} on SENT invitations past {@code expiresAt}. Housekeeping only —
 * reads and writes already treat such invitations as expired.
 */
@DisallowConcurrentExecution
public class InvitationExpirySweepJob implements Job {
    private static final Logger log = LoggerFactory.getLogger(InvitationExpirySweepJob.class);

    private final InvitationService invitationService;
    private final Clock clock;

    @Autowired
    public InvitationExpirySweepJob(InvitationService invitationService) {
        this(invitationService, Clock.systemUTC());
    }

    InvitationExpirySweepJob(InvitationService invitationService, Clock clock) {
        this.invitationService = invitationService;
        this.clock = clock;
    }

    @Override
    public void execute(JobExecutionContext jobExecutionContext) {
        int expired = invitationService.expireOverdueInvitations(clock.instant());
        if (expired > 0) {
            log.info("Expired {} invitation(s)", expired);
        }
    }
}
