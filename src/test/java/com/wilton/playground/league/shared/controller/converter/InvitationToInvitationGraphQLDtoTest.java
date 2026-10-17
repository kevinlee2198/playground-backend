package com.wilton.playground.league.shared.controller.converter;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.league.shared.domain.Invitation;
import com.wilton.playground.league.shared.domain.InvitationStatus;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class InvitationToInvitationGraphQLDtoTest {

    private final InvitationToInvitationGraphQLDto converter = new InvitationToInvitationGraphQLDto();

    @Nested
    class Status {

        @Test
        void sentPastExpiry_readsAsExpiredBeforeTheSweepRuns() {
            assertThat(statusOf(InvitationStatus.SENT, Instant.now().minus(Duration.ofMinutes(1))))
                    .isEqualTo(InvitationStatus.EXPIRED);
        }

        @Test
        void sentBeforeExpiry_staysSent() {
            assertThat(statusOf(InvitationStatus.SENT, Instant.now().plus(Duration.ofDays(1))))
                    .isEqualTo(InvitationStatus.SENT);
        }

        @Test
        void terminalStatusPastExpiry_isUnchanged() {
            assertThat(statusOf(InvitationStatus.ACCEPTED, Instant.now().minus(Duration.ofDays(1))))
                    .isEqualTo(InvitationStatus.ACCEPTED);
        }
    }

    private InvitationStatus statusOf(InvitationStatus status, Instant expiresAt) {
        Invitation invitation = new Invitation();
        invitation.setId(5L);
        invitation.setStatus(status);
        invitation.setExpiresAt(expiresAt);
        return converter.convert(invitation).status();
    }
}
