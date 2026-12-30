package com.wilton.playground.league.shared.controller.dto;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.league.shared.domain.Invitation;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class InvitationGraphQLDtoTest {

    @Test
    void theSameInvitationInTwoLiveEvents_isTwoKeys_soThatTheSecondIsReadAnew() {
        Invitation invitation = new Invitation(1L, 2L, 3L, Instant.EPOCH);

        InvitationGraphQLDto inTheFirst = InvitationGraphQLDto.of(invitation);
        InvitationGraphQLDto inTheSecond = InvitationGraphQLDto.of(invitation);

        assertThat(inTheFirst).isEqualTo(inTheFirst).isNotEqualTo(inTheSecond);
    }
}
