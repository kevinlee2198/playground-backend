package com.wilton.playground.league.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.wilton.playground.core.service.GameGroupAccessLookup.GroupAccess;
import com.wilton.playground.league.casual.domain.GroupMembership;
import com.wilton.playground.league.casual.domain.GroupRole;
import com.wilton.playground.league.casual.repository.GroupMembershipRepository;
import com.wilton.playground.league.competition.repository.LeagueMembershipRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRepository;
import com.wilton.playground.league.competition.repository.OrganizationAdminRepository;
import java.util.List;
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

    private LeaguePrincipalAttributeContributor contributor;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        contributor = new LeaguePrincipalAttributeContributor(
                organizationAdminRepository,
                leagueMembershipRepository,
                groupMembershipRepository,
                leagueTeamRepository);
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
