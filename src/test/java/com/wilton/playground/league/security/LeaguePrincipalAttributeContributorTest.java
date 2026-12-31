package com.wilton.playground.league.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.service.GameCommunityAccessLookup.CommunityAccess;
import com.wilton.playground.league.competition.repository.LeagueTeamPlayerRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRepository;
import com.wilton.playground.league.shared.domain.CommunityKind;
import com.wilton.playground.league.shared.domain.MembershipRole;
import com.wilton.playground.league.shared.repository.CommunityRoleRow;
import com.wilton.playground.league.shared.repository.MembershipRepository;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class LeaguePrincipalAttributeContributorTest {

    private static final Long USER_ID = 5L;

    @Mock
    private MembershipRepository membershipRepository;

    @Mock
    private LeagueTeamRepository leagueTeamRepository;

    @Mock
    private LeagueTeamPlayerRepository teamPlayerRepository;

    private LeaguePrincipalAttributeContributor contributor;
    private PlaygroundPrincipal principal;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        contributor = new LeaguePrincipalAttributeContributor(
                membershipRepository, leagueTeamRepository, teamPlayerRepository);
        principal = TestConstants.principal(USER_ID);
    }

    private void stubRoles(CommunityRoleRow... rows) {
        when(membershipRepository.findRoleRowsByUserId(USER_ID)).thenReturn(List.of(rows));
    }

    private static CommunityRoleRow row(CommunityKind kind, Long communityId, MembershipRole role) {
        CommunityRoleRow row = mock(CommunityRoleRow.class);
        when(row.getKind()).thenReturn(kind);
        when(row.getCommunityId()).thenReturn(communityId);
        when(row.getRole()).thenReturn(role);
        return row;
    }

    @Test
    void communityRoles_sortsTheRolesByKind_andAsksOnce() {
        CommunityRoleRow league = row(CommunityKind.LEAGUE, 1L, MembershipRole.MEMBER);
        CommunityRoleRow group = row(CommunityKind.GROUP, 2L, MembershipRole.ADMIN);
        CommunityRoleRow organization = row(CommunityKind.ORGANIZATION, 3L, MembershipRole.ADMIN);
        stubRoles(league, group, organization);

        CommunityRoles roles = contributor.communityRoles(principal);

        assertThat(roles.leagueRoles()).isEqualTo(Map.of(1L, MembershipRole.MEMBER));
        assertThat(roles.groupRoles()).isEqualTo(Map.of(2L, MembershipRole.ADMIN));
        assertThat(roles.organizationIds()).containsExactly(3L);
        contributor.communityRoles(principal);
        contributor.load(principal);
        verify(membershipRepository, times(1)).findRoleRowsByUserId(USER_ID);
    }

    @Test
    void aLeagueThatComesTwice_isAdministered_whicheverRowIsFirst() {
        CommunityRoleRow ownAdmin = row(CommunityKind.LEAGUE, 1L, MembershipRole.ADMIN);
        CommunityRoleRow ownMember = row(CommunityKind.LEAGUE, 1L, MembershipRole.MEMBER);
        CommunityRoleRow otherScorekeeper = row(CommunityKind.LEAGUE, 2L, MembershipRole.SCOREKEEPER);
        CommunityRoleRow otherAdmin = row(CommunityKind.LEAGUE, 2L, MembershipRole.ADMIN);
        stubRoles(ownAdmin, ownMember, otherScorekeeper, otherAdmin);

        assertThat(contributor.communityRoles(principal).leagueRoles())
                .isEqualTo(Map.of(1L, MembershipRole.ADMIN, 2L, MembershipRole.ADMIN));
    }

    @Nested
    class GameCommunityAccess {

        @Test
        void leagues_areSortedByWhatThePersonIsThere() {
            CommunityRoleRow admin = row(CommunityKind.LEAGUE, 1L, MembershipRole.ADMIN);
            CommunityRoleRow member = row(CommunityKind.LEAGUE, 2L, MembershipRole.MEMBER);
            CommunityRoleRow scorekeeper = row(CommunityKind.LEAGUE, 3L, MembershipRole.SCOREKEEPER);
            stubRoles(admin, member, scorekeeper);

            CommunityAccess access = contributor.load(principal);

            assertThat(access.memberLeagueIds()).containsExactlyInAnyOrder(1L, 2L, 3L);
            assertThat(access.adminLeagueIds()).containsExactly(1L);
            assertThat(access.scorekeeperLeagueIds()).containsExactly(3L);
        }

        @Test
        void memberGroups_includeTheOnesAdministered() {
            CommunityRoleRow member = row(CommunityKind.GROUP, 10L, MembershipRole.MEMBER);
            CommunityRoleRow admin = row(CommunityKind.GROUP, 11L, MembershipRole.ADMIN);
            stubRoles(member, admin);

            CommunityAccess access = contributor.load(principal);

            assertThat(access.memberGroupIds()).containsExactlyInAnyOrder(10L, 11L);
            assertThat(access.adminGroupIds()).containsExactly(11L);
        }

        @Test
        void withoutMemberships_everythingIsEmpty() {
            stubRoles();

            assertThat(contributor.load(principal))
                    .isEqualTo(new CommunityAccess(Set.of(), Set.of(), Set.of(), Set.of(), Set.of()));
        }
    }

    @Test
    void leagueTeams_areThoseTheyLeadAndThoseTheyPlayFor_andAreAskedOnce() {
        when(teamPlayerRepository.findTeamIdsWhereCaptain(USER_ID)).thenReturn(Set.of(60L));
        when(teamPlayerRepository.findTeamIdsWherePlayer(USER_ID)).thenReturn(Set.of(60L, 61L));

        for (int time = 0; time < 2; time++) {
            assertThat(contributor.captainOfLeagueTeamIds(principal)).containsExactly(60L);
            assertThat(contributor.playsForLeagueTeamIds(principal)).containsExactlyInAnyOrder(60L, 61L);
        }

        verify(teamPlayerRepository, times(1)).findTeamIdsWhereCaptain(USER_ID);
        verify(teamPlayerRepository, times(1)).findTeamIdsWherePlayer(USER_ID);
    }

    @Nested
    class GameParentAdminIds {

        @Test
        void aLeagueOrAGroup_hasTheAdministratorsOfThatCommunity() {
            when(membershipRepository.findUserIdsOfAdmins(1L)).thenReturn(Set.of(11L, 12L));
            when(membershipRepository.findUserIdsOfAdmins(3L)).thenReturn(Set.of(21L));

            assertThat(contributor.adminIds(1L, null)).containsExactlyInAnyOrder(11L, 12L);
            assertThat(contributor.adminIds(null, 3L)).containsExactly(21L);
        }

        @Test
        void neither_emptyWithNoQuery() {
            assertThat(contributor.adminIds(null, null)).isEmpty();
            verifyNoInteractions(membershipRepository, leagueTeamRepository);
        }
    }
}
