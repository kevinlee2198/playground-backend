package com.wilton.playground.league.shared.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.common.repository.CommunityRows;
import com.wilton.playground.common.repository.MembershipRows;
import com.wilton.playground.league.shared.domain.CommunityKind;
import com.wilton.playground.league.shared.domain.MembershipRole;
import java.time.Instant;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

class MembershipRepositoryTest extends AbstractDataJpaTest {

    private static final Long CREATOR_ID = 40L;
    private static final Long USER_A_ID = 41L;
    private static final Long USER_B_ID = 42L;
    private static final Instant JOINED = Instant.parse("2026-02-01T00:00:00Z");
    private static final Instant ENDED = Instant.parse("2026-03-01T00:00:00Z");

    @Autowired
    private MembershipRepository membershipRepository;

    @Autowired
    private JdbcTemplate jdbc;

    private CommunityRows communities;
    private MembershipRows memberships;
    private Long organizationId;
    private Long leagueId;

    @BeforeEach
    void setUp() {
        insertUser(CREATOR_ID);
        insertUser(USER_A_ID);
        insertUser(USER_B_ID);
        communities = new CommunityRows(jdbc);
        memberships = new MembershipRows(jdbc);
        organizationId = communities.organization(CREATOR_ID, "Test Org");
        leagueId = communities.league(organizationId, CREATOR_ID, "Test League");
    }

    @Test
    void aSecondActiveMembership_isRefused() {
        memberships.add(leagueId, USER_A_ID, "ADMIN");

        assertThatThrownBy(() -> memberships.add(leagueId, USER_A_ID, "MEMBER"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("membership_active_uidx");
    }

    @Test
    void anEndedMembership_andANewOne_standSideBySide() {
        memberships.add(leagueId, USER_A_ID, "MEMBER", JOINED, ENDED);
        memberships.add(leagueId, USER_A_ID, "MEMBER");

        assertThat(membershipRepository.findByCommunityIdAndPerson_UserIdAndEndedAtIsNull(leagueId, USER_A_ID))
                .hasValueSatisfying(active -> {
                    assertThat(active.getUserId()).isEqualTo(USER_A_ID);
                    assertThat(active.getEndedAt()).isNull();
                });
    }

    @Test
    void aReasonWithoutAnEnd_isRefused() {
        memberships.add(leagueId, USER_A_ID, "MEMBER");

        assertThatThrownBy(() ->
                        jdbc.update("update membership set end_reason = 'REMOVED' where community_id = ?", leagueId))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("membership_reason_only_with_an_end");
    }

    @Test
    void countsAndUserIds_takeActiveMembershipsOnly() {
        memberships.add(leagueId, CREATOR_ID, "ADMIN");
        memberships.add(leagueId, USER_A_ID, "MEMBER");
        memberships.add(leagueId, USER_B_ID, "ADMIN", JOINED, ENDED);

        assertThat(membershipRepository.countByCommunityIdAndEndedAtIsNull(leagueId))
                .isEqualTo(2);
        assertThat(membershipRepository.findUserIds(leagueId)).containsExactlyInAnyOrder(CREATOR_ID, USER_A_ID);
        assertThat(membershipRepository.findUserIdsByRole(leagueId, MembershipRole.ADMIN))
                .containsExactly(CREATOR_ID);
    }

    @Test
    void theAdministratorsOfALeague_includeThoseOfItsOrganization_andNoFormerOnes() {
        Long otherLeagueId = communities.league(null, CREATOR_ID, "Other League");
        memberships.add(leagueId, USER_A_ID, "ADMIN");
        memberships.add(organizationId, CREATOR_ID, "ADMIN");
        memberships.add(organizationId, USER_B_ID, "ADMIN", JOINED, ENDED);
        memberships.add(otherLeagueId, USER_B_ID, "ADMIN");

        assertThat(membershipRepository.findUserIdsOfAdmins(leagueId)).containsExactlyInAnyOrder(USER_A_ID, CREATOR_ID);
        assertThat(membershipRepository.findUserIdsOfAdmins(otherLeagueId)).containsExactly(USER_B_ID);
    }

    @Test
    void oneAdministrator_countsActiveOnesOnly_andLeavesOutTheLeaguesOfAnOrganization() {
        Long ownLeagueId = communities.league(null, CREATOR_ID, "Own League");
        Long groupId = communities.group(CREATOR_ID, "Two Administrators");
        Long notAskedId = communities.group(CREATOR_ID, "Not Asked");
        memberships.add(leagueId, USER_A_ID, "ADMIN");
        memberships.add(organizationId, USER_A_ID, "ADMIN");
        memberships.add(ownLeagueId, USER_A_ID, "ADMIN");
        memberships.add(ownLeagueId, USER_B_ID, "ADMIN", JOINED, ENDED);
        memberships.add(ownLeagueId, CREATOR_ID, "MEMBER");
        memberships.add(groupId, USER_A_ID, "ADMIN");
        memberships.add(groupId, USER_B_ID, "ADMIN");
        memberships.add(notAskedId, USER_A_ID, "ADMIN");

        assertThat(membershipRepository.findCommunityIdsWithOneAdmin(
                        Set.of(leagueId, organizationId, ownLeagueId, groupId)))
                .containsExactlyInAnyOrder(organizationId, ownLeagueId);
    }

    @Test
    void theRolesOfOnePerson_nameTheKindOfEachCommunity_andIncludeTheLeaguesOfTheirOrganizations() {
        Long groupId = communities.group(CREATOR_ID, "Test Group");
        memberships.add(leagueId, USER_A_ID, "MEMBER");
        memberships.add(groupId, USER_A_ID, "ADMIN");
        memberships.add(organizationId, USER_A_ID, "ADMIN");
        memberships.add(leagueId, USER_B_ID, "ADMIN");
        memberships.add(groupId, USER_B_ID, "ADMIN", JOINED, ENDED);
        memberships.add(organizationId, USER_B_ID, "ADMIN", JOINED, ENDED);

        assertThat(membershipRepository.findRoleRowsByUserId(USER_A_ID))
                .extracting(CommunityRoleRow::getKind, CommunityRoleRow::getCommunityId, CommunityRoleRow::getRole)
                .containsExactlyInAnyOrder(
                        tuple(CommunityKind.LEAGUE, leagueId, MembershipRole.MEMBER),
                        tuple(CommunityKind.LEAGUE, leagueId, MembershipRole.ADMIN),
                        tuple(CommunityKind.GROUP, groupId, MembershipRole.ADMIN),
                        tuple(CommunityKind.ORGANIZATION, organizationId, MembershipRole.ADMIN));
        assertThat(membershipRepository.findRoleRowsByUserId(USER_B_ID))
                .extracting(CommunityRoleRow::getKind, CommunityRoleRow::getCommunityId, CommunityRoleRow::getRole)
                .containsExactly(tuple(CommunityKind.LEAGUE, leagueId, MembershipRole.ADMIN));
    }

    private void insertUser(Long id) {
        jdbc.update("""
                        insert into playground_user (id, keycloak_sub, username, first_name, last_name, locale)
                        values (?, ?, ?, 'Test', 'User', 'en')
                        """, id, "ms-sub-" + id, "ms-user-" + id);
        jdbc.update("insert into person (user_id) values (?)", id);
    }
}
