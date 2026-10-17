package com.wilton.playground.league.job;

import static org.mockito.Mockito.verify;

import com.wilton.playground.league.shared.service.InvitationService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.quartz.JobExecutionContext;

class InvitationExpirySweepJobTest {

    private static final Instant NOW = Instant.parse("2026-06-01T12:10:00Z");

    @Mock
    private InvitationService invitationService;

    @Mock
    private JobExecutionContext jobExecutionContext;

    private InvitationExpirySweepJob job;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        job = new InvitationExpirySweepJob(invitationService, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Nested
    class Execute {

        @Test
        void expiresInvitationsOverdueAtTheClocksInstant() {
            job.execute(jobExecutionContext);

            verify(invitationService).expireOverdueInvitations(NOW);
        }
    }
}
