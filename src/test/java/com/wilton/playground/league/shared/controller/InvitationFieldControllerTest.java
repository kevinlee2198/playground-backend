package com.wilton.playground.league.shared.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.league.shared.controller.dto.InvitationGraphQLDto;
import com.wilton.playground.league.shared.domain.InvitationStatus;
import com.wilton.playground.league.shared.domain.MembershipRole;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.security.InvitationOwnerReadGate;
import com.wilton.playground.league.shared.security.OwnerArchiveGate;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.core.convert.ConversionService;

class InvitationFieldControllerTest {

    private static final Long SHARED_ID = 7L;

    @Mock
    private InvitationOwnerReadGate ownerReadGate;

    @Mock
    private OwnerArchiveGate ownerArchiveGate;

    @Mock
    private PlaygroundUserService playgroundUserService;

    @Mock
    private ConversionService conversionService;

    private InvitationFieldController controller;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        controller = new InvitationFieldController(
                ownerReadGate, ownerArchiveGate, playgroundUserService, conversionService);
    }

    /** A League and a Group can share an id: only the invitation whose own owner type is archived reads true. */
    @Test
    void ownerArchived_leagueAndGroupShareId_onlyTheArchivedOwnersInvitationIsTrue() {
        InvitationGraphQLDto leagueInvitation = invitation(1L, OwnerType.LEAGUE);
        InvitationGraphQLDto groupInvitation = invitation(2L, OwnerType.GROUP);
        when(ownerArchiveGate.archivedIds(OwnerType.LEAGUE, Set.of(SHARED_ID))).thenReturn(Set.of());
        when(ownerArchiveGate.archivedIds(OwnerType.GROUP, Set.of(SHARED_ID))).thenReturn(Set.of(SHARED_ID));

        Map<InvitationGraphQLDto, Boolean> result =
                controller.ownerArchived(List.of(leagueInvitation, groupInvitation));

        assertThat(result).containsEntry(leagueInvitation, false).containsEntry(groupInvitation, true);
    }

    @Test
    void ownerArchived_sharedIdArchivedAsLeagueOnly_groupInvitationStaysFalse() {
        InvitationGraphQLDto leagueInvitation = invitation(1L, OwnerType.LEAGUE);
        InvitationGraphQLDto groupInvitation = invitation(2L, OwnerType.GROUP);
        when(ownerArchiveGate.archivedIds(OwnerType.LEAGUE, Set.of(SHARED_ID))).thenReturn(Set.of(SHARED_ID));
        when(ownerArchiveGate.archivedIds(OwnerType.GROUP, Set.of(SHARED_ID))).thenReturn(Set.of());

        Map<InvitationGraphQLDto, Boolean> result =
                controller.ownerArchived(List.of(leagueInvitation, groupInvitation));

        assertThat(result).containsEntry(leagueInvitation, true).containsEntry(groupInvitation, false);
    }

    /** An invitation that cannot be told (expired) never reaches the lookup and reads false. */
    @Test
    void ownerArchived_expiredInvitation_notLookedUp_false() {
        InvitationGraphQLDto expired = new InvitationGraphQLDto(
                3L,
                OwnerType.LEAGUE,
                SHARED_ID,
                null,
                9L,
                1L,
                MembershipRole.MEMBER,
                InvitationStatus.SENT,
                null,
                Instant.now().minus(1, ChronoUnit.HOURS),
                Instant.now().minus(2, ChronoUnit.DAYS),
                Instant.now().minus(2, ChronoUnit.DAYS));

        Map<InvitationGraphQLDto, Boolean> result = controller.ownerArchived(List.of(expired));

        assertThat(result).containsEntry(expired, false);
        verify(ownerArchiveGate).archivedIds(OwnerType.LEAGUE, Set.of());
        verify(ownerArchiveGate).archivedIds(OwnerType.GROUP, Set.of());
    }

    private static InvitationGraphQLDto invitation(Long id, OwnerType ownerType) {
        return new InvitationGraphQLDto(
                id,
                ownerType,
                SHARED_ID,
                null,
                9L,
                1L,
                MembershipRole.MEMBER,
                InvitationStatus.SENT,
                null,
                Instant.now().plus(7, ChronoUnit.DAYS),
                Instant.now(),
                Instant.now());
    }
}
