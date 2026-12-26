package com.wilton.playground.integration;

import static com.wilton.playground.integration.ArchiveRaceSupport.DONE;
import static com.wilton.playground.integration.ArchiveRaceSupport.outcome;
import static com.wilton.playground.integration.ArchiveRaceSupport.principal;
import static com.wilton.playground.integration.ArchiveRaceSupport.typename;
import static com.wilton.playground.integration.ArchiveRaceSupport.waiterBehind;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.integration.ArchiveRaceSupport.Caller;
import java.util.List;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

class TeamInstanceDeletionRaceIntegrationTest extends AbstractIntegrationTest {

    private static final int ROUNDS = 3;

    @Autowired
    private GameParticipantService gameParticipantService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbc;

    private Caller adminCaller;
    private PlaygroundPrincipal admin;
    private Caller player;
    private Long homeId;

    @BeforeEach
    void setUp() {
        HttpGraphQlTester adminTester = authenticatedTester("team-delete-admin");
        adminCaller = new Caller(adminTester, getCurrentUserId(adminTester), "team-delete-admin");
        admin = principal(adminCaller);
        LeagueTestFixtures leagues = new LeagueTestFixtures(adminTester);
        String leagueId = leagues.createLeague(leagues.createOrganization("Delete Org"), "Delete League", "PUBLIC");
        String seasonId = leagues.createSeason(leagueId);
        String homeTeamId = leagues.createTeam(seasonId, "Home");
        HttpGraphQlTester playerTester = authenticatedTester("team-delete-player");
        player = new Caller(playerTester, getCurrentUserId(playerTester), "team-delete-player");
        leagues.addMember(leagueId, playerTester, player.id());
        leagues.addPlayerToTeam(homeTeamId, leagues.leaguePlayerId(leagueId, player.id()));
        String gameId =
                leagues.scheduleGame(leagueId, seasonId, homeTeamId, leagues.createTeam(seasonId, "Away"), "PUBLIC");
        homeId = Long.valueOf(leagues.teamInstanceId(gameId, "Home"));
    }

    @RepeatedTest(ROUNDS)
    void deletingATeamWhileItsMemberIsRemoved_doesNotDeadlock() throws Exception {
        assertNoDeadlock(() -> gameParticipantService.deleteTeamInstance(homeId, admin));
    }

    @Test
    void addingSomeoneToATeamWhileItIsDeleted_isRefused() throws Exception {
        List<String> outcomes = behindTheMemberRow(
                () -> gameParticipantService.deleteTeamInstance(homeId, admin),
                () -> typename(adminCaller, addUserCall(admin.id())));

        assertThat(outcomes).containsExactly(DONE, "RefusedError");
    }

    @Test
    void addingAMemberWhoBlockedTheCallerWhileTheyAreRemoved_doesNotAddThemAgain() throws Exception {
        assertThat(typename(player, "blockUser(input: { userId: %d })".formatted(admin.id())))
                .isEqualTo("BlockUserResponse");

        String answer = waiterBehind(
                transactionManager,
                jdbc,
                "team",
                () -> {
                    jdbc.queryForObject("SELECT id FROM team_instance WHERE id = ? FOR UPDATE", Long.class, homeId);
                    jdbc.update("DELETE FROM team_instance_members WHERE team_instance_id = ?", homeId);
                },
                "team_instance",
                () -> typename(adminCaller, addUserCall(player.id())));

        assertThat(answer).isEqualTo("RefusedError");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM team_instance_members", Integer.class))
                .isZero();
    }

    private String addUserCall(Long userId) {
        return "addUserToTeamInstance(input: { teamInstanceId: %d, userId: %d })".formatted(homeId, userId);
    }

    private void assertNoDeadlock(Runnable delete) throws Exception {
        List<String> outcomes = behindTheMemberRow(
                delete,
                () -> outcome(() -> gameParticipantService.removeUserFromTeamInstance(homeId, player.id(), admin)));

        assertThat(outcomes).containsExactly(DONE, "ResourceNotFoundException");
    }

    private List<String> behindTheMemberRow(Runnable delete, Callable<String> second) throws Exception {
        try (GameRowLockGate gate = GameRowLockGate.holding(
                transactionManager,
                jdbc,
                "team member",
                () -> jdbc.queryForObject(
                        "SELECT user_id FROM team_instance_members WHERE team_instance_id = ? FOR UPDATE",
                        Long.class,
                        homeId))) {
            return gate.runInQueueOrder(() -> outcome(delete), second);
        }
    }
}
