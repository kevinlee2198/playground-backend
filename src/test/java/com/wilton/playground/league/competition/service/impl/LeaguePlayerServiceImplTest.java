package com.wilton.playground.league.competition.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.domain.LeagueTeamRoster;
import com.wilton.playground.league.competition.domain.LeagueVisibility;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRosterRepository;
import com.wilton.playground.league.competition.service.dto.SwapLeagueTeamPlayerResult;
import com.wilton.playground.league.exception.ArchivedLeagueTeamException;
import com.wilton.playground.league.exception.InsufficientLeagueRoleException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.exception.LeaguePlayerNotFoundException;
import com.wilton.playground.league.exception.LeagueTeamNotFoundException;
import com.wilton.playground.league.shared.domain.Membership;
import com.wilton.playground.league.shared.repository.MembershipRepository;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.service.Communities;
import com.wilton.playground.user.domain.Person;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.security.access.AccessDeniedException;

class LeaguePlayerServiceImplTest {

    private static final Long LEAGUE_ID = 100L;
    private static final Long OTHER_LEAGUE_ID = 200L;
    private static final Long TEAM_ID = 50L;
    private static final Long MEMBER_ID = 300L;
    private static final Long OTHER_MEMBER_ID = 301L;
    private static final Long PERSON_ID = 7L;
    private static final Long OTHER_PERSON_ID = 8L;

    @Mock
    private LeagueTeamRepository teamRepository;

    @Mock
    private LeagueTeamRosterRepository rosterRepository;

    @Mock
    private LeagueRepository leagueRepository;

    @Mock
    private MembershipRepository membershipRepository;

    @Mock
    private Communities communities;

    @Mock
    private LeaguePermissionContext permissionContext;

    private final PlaygroundPrincipal principal = TestConstants.principal1();
    private League league;
    private LeagueTeam team;
    private LeaguePlayerServiceImpl service;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new LeaguePlayerServiceImpl(
                teamRepository,
                rosterRepository,
                leagueRepository,
                membershipRepository,
                communities,
                permissionContext);
        league = new League();
        league.setId(LEAGUE_ID);
        league.setVisibility(LeagueVisibility.PUBLIC);
        team = new LeagueTeam();
        team.setId(TEAM_ID);
        when(teamRepository.findLeagueIdById(TEAM_ID)).thenReturn(Optional.of(LEAGUE_ID));
        when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league));
        when(teamRepository.findById(TEAM_ID)).thenReturn(Optional.of(team));
        when(rosterRepository.save(any(LeagueTeamRoster.class))).thenAnswer(inv -> inv.getArgument(0));
        stubMember(MEMBER_ID, LEAGUE_ID, PERSON_ID);
        stubMember(OTHER_MEMBER_ID, LEAGUE_ID, OTHER_PERSON_ID);
    }

    @Test
    void locksTheLeague_thenAsks_thenReadsTheMember() {
        service.addPlayerToTeam(TEAM_ID, MEMBER_ID, principal);

        InOrder order = inOrder(communities, permissionContext, membershipRepository, rosterRepository);
        order.verify(communities).lock(league);
        order.verify(permissionContext).assertAllowed(any(), any(), eq(PlaygroundResourceAction.UPDATE));
        order.verify(membershipRepository).findByIdAndEndedAtIsNull(MEMBER_ID);
        order.verify(rosterRepository).save(any());
    }

    @Test
    void whoIsOnTheTeam_keepsTheirPlace() {
        LeagueTeamRoster place = stubPlace(PERSON_ID);

        assertThat(service.addPlayerToTeam(TEAM_ID, MEMBER_ID, principal)).isSameAs(place);
        verifyNothingWritten();
    }

    @Test
    void aMemberOfAnotherLeague_andOneWhoIsOut_areNotFoundAlike() {
        stubMember(MEMBER_ID, OTHER_LEAGUE_ID, PERSON_ID);
        when(membershipRepository.findByIdAndEndedAtIsNull(OTHER_MEMBER_ID)).thenReturn(Optional.empty());

        for (Long memberId : List.of(MEMBER_ID, OTHER_MEMBER_ID)) {
            assertThatThrownBy(() -> service.addPlayerToTeam(TEAM_ID, memberId, principal))
                    .isInstanceOfSatisfying(
                            LeaguePlayerNotFoundException.class,
                            e -> assertThat(e.getMemberId()).isEqualTo(memberId));
        }
        verifyNothingWritten();
    }

    @Test
    void removing_endsThePlace_andWhoHasNone_isNotFound() {
        LeagueTeamRoster place = stubPlace(PERSON_ID);

        assertThat(service.removePlayerFromTeam(TEAM_ID, MEMBER_ID, principal)).isSameAs(place);
        assertThat(place.getRemovedAt()).isNotNull();
        assertThatThrownBy(() -> service.removePlayerFromTeam(TEAM_ID, OTHER_MEMBER_ID, principal))
                .isInstanceOf(LeaguePlayerNotFoundException.class);
    }

    @Test
    void swapping_endsOnePlace_andMakesTheOther() {
        LeagueTeamRoster place = stubPlace(PERSON_ID);

        SwapLeagueTeamPlayerResult result = service.swapTeamPlayer(TEAM_ID, MEMBER_ID, OTHER_MEMBER_ID, principal);

        assertThat(result.removedEntry()).isSameAs(place);
        assertThat(place.getRemovedAt()).isNotNull();
        assertThat(result.addedEntry().getPerson().getId()).isEqualTo(OTHER_PERSON_ID);
        assertThat(result.addedEntry().getTeamId()).isEqualTo(TEAM_ID);
        assertThat(result.addedEntry().getRemovedAt()).isNull();
    }

    @Test
    void swappingSomebodyWithThemselves_isRefusedBeforeAnythingIsRead() {
        assertThatThrownBy(() -> service.swapTeamPlayer(TEAM_ID, MEMBER_ID, MEMBER_ID, principal))
                .isInstanceOf(IllegalArgumentException.class);

        verifyNoInteractions(teamRepository, rosterRepository, permissionContext);
    }

    @Test
    void anArchivedTeam_takesNoChange() {
        team.setArchivedAt(Instant.EPOCH);

        assertEachChange(ArchivedLeagueTeamException.class);
    }

    @Test
    void anArchivedLeague_isSaidFirst() {
        league.setArchivedAt(Instant.EPOCH);
        team.setArchivedAt(Instant.EPOCH);

        assertEachChange(LeagueArchivedException.class);
    }

    @Test
    void whoRunsNothing_isTheSameToldOfAnArchivedLeague() {
        league.setArchivedAt(Instant.EPOCH);
        doThrow(new AccessDeniedException("nope")).when(permissionContext).assertAllowed(any(), any(), any());

        assertEachChange(InsufficientLeagueRoleException.class);
    }

    @Test
    void whoMayNotReadTheLeague_isToldThereIsNoSuchTeam() {
        doThrow(new AccessDeniedException("nope")).when(permissionContext).assertAllowed(any(), any(), any());
        doThrow(new LeagueTeamNotFoundException(TEAM_ID))
                .when(permissionContext)
                .requireReadable(any(), any(), any());

        assertEachChange(LeagueTeamNotFoundException.class);
    }

    private void assertEachChange(Class<? extends Exception> refusal) {
        for (ThrowingCallable change : List.<ThrowingCallable>of(
                () -> service.addPlayerToTeam(TEAM_ID, MEMBER_ID, principal),
                () -> service.removePlayerFromTeam(TEAM_ID, MEMBER_ID, principal),
                () -> service.swapTeamPlayer(TEAM_ID, MEMBER_ID, OTHER_MEMBER_ID, principal))) {
            assertThatThrownBy(change).isInstanceOf(refusal);
        }
        verifyNoInteractions(rosterRepository, membershipRepository);
    }

    private void verifyNothingWritten() {
        verify(rosterRepository, never()).save(any());
    }

    private void stubMember(Long memberId, Long leagueId, Long personId) {
        Person person = Person.member("Sam", 1L);
        person.setId(personId);
        when(membershipRepository.findByIdAndEndedAtIsNull(memberId))
                .thenReturn(
                        Optional.of(Membership.ofTypedName(leagueId, person, Instant.EPOCH, new UUID(0, memberId))));
    }

    private LeagueTeamRoster stubPlace(Long personId) {
        LeagueTeamRoster place = new LeagueTeamRoster();
        place.setTeamId(TEAM_ID);
        when(rosterRepository.findByTeamIdAndPerson_IdAndRemovedAtIsNull(TEAM_ID, personId))
                .thenReturn(Optional.of(place));
        return place;
    }
}
