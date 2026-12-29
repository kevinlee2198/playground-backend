package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.league.shared.service.MembershipService;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;

class LeavingACommunityIntegrationTest extends AbstractFollowIntegrationTest {

    private static final String LAST_ADMIN = "LastAdminError";

    private enum Kind {
        LEAGUE("leaveLeague(leagueId: %s)", "archiveLeague(leagueId: %s)"),
        GROUP("leaveGroup(groupId: %s)", "archiveGroup(groupId: %s)"),
        ORGANIZATION("leaveOrganization(organizationId: %s)", "archiveOrganization(organizationId: %s)");

        private final String leave;
        private final String archive;

        Kind(String leave, String archive) {
            this.leave = leave;
            this.archive = archive;
        }
    }

    @Autowired
    private MembershipService membershipService;

    private Account founder;
    private Account other;
    private LeagueTestFixtures leagues;
    private GroupTestFixtures groups;

    @BeforeEach
    void people() {
        founder = account("leaving-founder");
        other = account("leaving-other");
        leagues = new LeagueTestFixtures(founder.tester());
        groups = new GroupTestFixtures(founder.tester());
    }

    @ParameterizedTest
    @EnumSource(Kind.class)
    void twoLastAdministratorsLeaveAtOnce_oneStays(Kind kind) throws Exception {
        String community = communityOfTwoAdministrators(kind);

        List<String> answers = whileTheirRowsAreHeld(
                community, founder, kind.leave.formatted(community), other, kind.leave.formatted(community));

        assertThat(answers).containsExactlyInAnyOrder(success(kind.leave), LAST_ADMIN);
        assertThat(active(community, founder) + active(community, other)).isOne();
    }

    @Test
    void twoLastAdministratorsOfALeagueInAnOrganizationLeaveAtOnce_bothGo() throws Exception {
        String league = leagues.createLeague(leagues.createOrganization("Metro"), "Hoops", "PUBLIC");
        leagues.addMember(league, other.tester(), other.id());
        leagues.promoteToAdmin(league, other.id());

        List<String> answers = whileTheirRowsAreHeld(
                league, founder, Kind.LEAGUE.leave.formatted(league), other, Kind.LEAGUE.leave.formatted(league));

        assertThat(answers).containsOnly("LeaveLeagueResponse");
        assertThat(active(league, founder) + active(league, other)).isZero();
    }

    @ParameterizedTest
    @EnumSource(Kind.class)
    void theLastAdministrator_cannotLeave_butCanCloseIt(Kind kind) {
        String community = community(kind);

        assertThat(answer(founder, kind.leave.formatted(community))).isEqualTo(LAST_ADMIN);
        assertThat(active(community, founder)).isOne();
        assertThat(answer(founder, kind.archive.formatted(community))).isEqualTo(success(kind.archive));
    }

    @Test
    void theLastAdministratorOfALeagueInAnOrganization_leaves_andTheOrganizationStillRunsIt() {
        String league = leagues.createLeague(leagues.createOrganization("Metro"), "Hoops", "UNLISTED");
        leagues.addMember(league, other.tester(), other.id());

        assertThat(answer(founder, Kind.LEAGUE.leave.formatted(league))).isEqualTo("LeaveLeagueResponse");

        assertThat(answer(founder, "updateLeague(input: { leagueId: %s, name: \"Renamed\" })".formatted(league)))
                .isEqualTo("UpdateLeagueResponse");
        leagues.createTeam(leagues.createSeason(league), "Reds");
        leagues.promoteToAdmin(league, other.id());
        assertThat(answer(
                        founder,
                        "demoteFromLeagueAdmin(input: { leagueId: %s, userId: %d })".formatted(league, other.id())))
                .isEqualTo("DemoteFromLeagueAdminResponse");
        assertThat(answer(
                        founder,
                        "removeLeagueMember(input: { leagueId: %s, userId: %d })".formatted(league, other.id())))
                .isEqualTo("RemoveLeagueMemberResponse");
    }

    @Test
    void leavingAndBeingRemovedAtOnce_endsTheMembershipOnce() throws Exception {
        String group = groups.createGroup("Pickup");
        groups.addGroupMember(group, other.id());

        List<String> answers = whileTheirRowsAreHeld(
                group,
                other,
                Kind.GROUP.leave.formatted(group),
                founder,
                "removeGroupMember(input: { groupId: %s, userId: %d })".formatted(group, other.id()));

        assertThat(answers).containsExactly("LeaveGroupResponse", "GroupNotFoundError");
        assertThat(membershipRows.howItEnded(Long.valueOf(group), other.id())).isEqualTo("LEFT");
    }

    @Test
    void twoLastAdministratorsDemoteEachOtherAtOnce_oneStaysAdministrator() throws Exception {
        String group = communityOfTwoAdministrators(Kind.GROUP);
        String demote = "demoteFromGroupAdmin(input: { groupId: %s, userId: %d })";

        List<String> answers = whileTheirRowsAreHeld(
                group, founder, demote.formatted(group, other.id()), other, demote.formatted(group, founder.id()));

        assertThat(answers).containsExactly("DemoteFromGroupAdminResponse", "InsufficientGroupRoleError");
        assertThat(jdbcTemplate.queryForObject(
                        "select count(*) from membership where community_id = ? and role = 'ADMIN' and ended_at is null",
                        Integer.class,
                        Long.valueOf(group)))
                .isOne();
    }

    @Test
    void endingAllMemberships_takesThePersonOutOfEverything_andOutOfTheChats() {
        String league = leagues.createLeague(null, "Hoops", "PUBLIC");
        leagues.addMember(league, other.tester(), other.id());
        String group = groups.createGroup("Pickup");
        groups.addGroupMember(group, other.id());
        String ownGroup = new GroupTestFixtures(other.tester()).createGroup("Alone");
        String organization = leagues.createOrganization("Metro");
        leagues.addOrgAdmin(organization, other.id());
        assertThat(chatsOf(other)).isEqualTo(3);

        membershipService.endAllMemberships(jdbcTemplate.queryForObject(
                "select id from person where user_id = ? and source is null", Long.class, other.id()));

        for (String community : List.of(league, group, ownGroup, organization)) {
            assertThat(active(community, other)).isZero();
        }
        assertThat(active(league, founder) + active(group, founder) + active(organization, founder))
                .isEqualTo(3);
        assertThat(chatsOf(other)).isZero();
    }

    private int chatsOf(Account account) {
        return jdbcTemplate.queryForObject(
                "select count(*) from chat_room_member where user_id = ?", Integer.class, account.id());
    }

    private List<String> whileTheirRowsAreHeld(
            String community, Account first, String firstCall, Account second, String secondCall) throws Exception {
        try (GameRowLockGate rows = GameRowLockGate.holding(
                transactionManager,
                jdbcTemplate,
                "members of " + community,
                () -> membershipRows.lock(Long.valueOf(community)))) {
            return rows.runInQueueOrder(() -> answer(first, firstCall), () -> answer(second, secondCall));
        }
    }

    private String communityOfTwoAdministrators(Kind kind) {
        String community = community(kind);
        switch (kind) {
            case LEAGUE -> {
                leagues.addMember(community, other.tester(), other.id());
                leagues.promoteToAdmin(community, other.id());
            }
            case GROUP -> {
                groups.addGroupMember(community, other.id());
                groups.promoteToGroupAdmin(community, other.id());
            }
            case ORGANIZATION -> leagues.addOrgAdmin(community, other.id());
        }
        return community;
    }

    private String community(Kind kind) {
        return switch (kind) {
            case LEAGUE -> leagues.createLeague(null, "Hoops", "PUBLIC");
            case GROUP -> groups.createGroup("Pickup");
            case ORGANIZATION -> leagues.createOrganization("Metro");
        };
    }

    private int active(String community, Account account) {
        return membershipRows.active(Long.valueOf(community), account.id());
    }

    private static String answer(Account caller, String call) {
        return (String) mutation(caller, call, "").get("__typename");
    }

    private static String success(String call) {
        String mutation = call.substring(0, call.indexOf('('));
        return mutation.substring(0, 1).toUpperCase() + mutation.substring(1) + "Response";
    }
}
