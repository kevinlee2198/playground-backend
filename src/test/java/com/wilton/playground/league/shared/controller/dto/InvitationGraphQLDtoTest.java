package com.wilton.playground.league.shared.controller.dto;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.league.shared.domain.InvitationStatus;
import com.wilton.playground.league.shared.domain.MembershipRole;
import com.wilton.playground.league.shared.domain.OwnerType;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/**
 * Invitation and InviteLink DTOs are {@code @BatchMapping} keys reachable from {@code notificationEvents}; with
 * value equality, two pushes of the same row on one subscription would share a cached {@code owner} (C3).
 */
class InvitationGraphQLDtoTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");

    @Test
    void invitationDtos_haveIdentityEquality() {
        InvitationGraphQLDto first = invitation();
        InvitationGraphQLDto second = invitation();

        assertThat(first).isNotEqualTo(second);
        assertThat(first).isEqualTo(first);

        InviteLinkGraphQLDto firstLink = inviteLink();
        InviteLinkGraphQLDto secondLink = inviteLink();

        assertThat(firstLink).isNotEqualTo(secondLink);
        assertThat(firstLink).isEqualTo(firstLink);
    }

    private static InvitationGraphQLDto invitation() {
        return new InvitationGraphQLDto(
                1L,
                OwnerType.LEAGUE,
                2L,
                null,
                3L,
                4L,
                MembershipRole.MEMBER,
                InvitationStatus.SENT,
                null,
                NOW,
                NOW,
                NOW);
    }

    private static InviteLinkGraphQLDto inviteLink() {
        return new InviteLinkGraphQLDto(
                1L, OwnerType.GROUP, 2L, 3L, "…abc123", MembershipRole.MEMBER, null, null, null, null, null, NOW);
    }
}
