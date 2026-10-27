package com.wilton.playground.league.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.core.service.GameGroupAccessLookup.GroupAccess;
import com.wilton.playground.league.casual.domain.GroupMembership;
import com.wilton.playground.league.casual.domain.GroupRole;
import com.wilton.playground.league.casual.repository.GroupMembershipRepository;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueMembership;
import com.wilton.playground.league.competition.domain.LeagueRole;
import com.wilton.playground.league.competition.domain.OrganizationAdmin;
import com.wilton.playground.league.competition.repository.LeagueMembershipRepository;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRepository;
import com.wilton.playground.league.competition.repository.OrganizationAdminRepository;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class LeaguePrincipalAttributeContributorTest {

    @Mock
    private OrganizationAdminRepository organizationAdminRepository;

    @Mock
    private LeagueMembershipRepository leagueMembershipRepository;

    @Mock
    private GroupMembershipRepository groupMembershipRepository;

    @Mock
    private LeagueTeamRepository leagueTeamRepository;

    @Mock
    private LeagueRepository leagueRepository;

    private LeaguePrincipalAttributeContributor contributor;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        contributor = new LeaguePrincipalAttributeContributor(
                organizationAdminRepository,
                leagueMembershipRepository,
                groupMembershipRepository,
                leagueTeamRepository,
                leagueRepository);
    }

    private static LeagueMembership leagueMembership(Long leagueId, LeagueRole role) {
        LeagueMembership membership = new LeagueMembership();
        membership.setLeagueId(leagueId);
        membership.setUserId(5L);
        membership.setRole(role);
        return membership;
    }

    private static OrganizationAdmin orgAdmin(Long organizationId) {
        OrganizationAdmin admin = new OrganizationAdmin();
        admin.setOrganizationId(organizationId);
        admin.setUserId(5L);
        return admin;
    }

    private static League league(Long id) {
        League league = new League();
        league.setId(id);
        return league;
    }

    @Nested
    class GameLeagueAccess {

        @Test
        void loadAdminLeagueIds_unionsLeagueAdminMembershipsAndLeaguesOfAdministeredOrgs() {
            when(leagueMembershipRepository.findByUserIdAndDepartedAtIsNull(5L))
                    .thenReturn(
                            List.of(leagueMembership(1L, LeagueRole.ADMIN), leagueMembership(2L, LeagueRole.MEMBER)));
            when(organizationAdminRepository.findByUserIdAndDepartedAtIsNull(5L))
                    .thenReturn(List.of(orgAdmin(9L)));
            when(leagueRepository.findByOrganizationIdIn(Set.of(9L))).thenReturn(List.of(league(3L), league(4L)));

            assertThat(contributor.loadAdminLeagueIds(5L)).containsExactlyInAnyOrder(1L, 3L, 4L);
        }

        @Test
        void loadAdminLeagueIds_noOrgAdmin_skipsOrganizationQuery() {
            when(leagueMembershipRepository.findByUserIdAndDepartedAtIsNull(5L))
                    .thenReturn(List.of(leagueMembership(1L, LeagueRole.ADMIN)));
            when(organizationAdminRepository.findByUserIdAndDepartedAtIsNull(5L))
                    .thenReturn(List.of());

            assertThat(contributor.loadAdminLeagueIds(5L)).containsExactly(1L);
            verify(leagueRepository, never()).findByOrganizationIdIn(any());
        }
    }

    private static GroupMembership membership(Long groupId, GroupRole role) {
        GroupMembership membership = new GroupMembership();
        membership.setGroupId(groupId);
        membership.setUserId(7L);
        membership.setRole(role);
        return membership;
    }

    @Nested
    class GameGroupAccess {

        @Test
        void load_membersIncludeAdmins_adminsOnlyAdminRole() {
            when(groupMembershipRepository.findByUserIdAndDepartedAtIsNull(7L))
                    .thenReturn(List.of(membership(10L, GroupRole.MEMBER), membership(11L, GroupRole.ADMIN)));

            GroupAccess access = contributor.load(7L);

            assertThat(access.memberGroupIds()).containsExactlyInAnyOrder(10L, 11L);
            assertThat(access.adminGroupIds()).containsExactly(11L);
        }

        @Test
        void load_noMemberships_returnsEmptySets() {
            when(groupMembershipRepository.findByUserIdAndDepartedAtIsNull(7L)).thenReturn(List.of());

            GroupAccess access = contributor.load(7L);

            assertThat(access.memberGroupIds()).isEmpty();
            assertThat(access.adminGroupIds()).isEmpty();
        }
    }
}
