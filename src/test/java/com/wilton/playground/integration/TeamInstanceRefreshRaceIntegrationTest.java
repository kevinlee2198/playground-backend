package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.core.repository.TeamInstanceRepository;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

class TeamInstanceRefreshRaceIntegrationTest extends AbstractIntegrationTest {

    private static final long WAITER_SECONDS = 15;

    @Autowired
    private TeamInstanceRepository teamInstanceRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbc;

    private HttpGraphQlTester admin;
    private LeagueTestFixtures leagues;
    private String leagueId;
    private String seasonId;
    private String homeTeamId;
    private Long rosteredId;
    private Long outsiderId;

    @BeforeEach
    void setUp() {
        admin = authenticatedTester("team-refresh-admin");
        provisionUser(admin);
        leagues = new LeagueTestFixtures(admin);
        leagueId = leagues.createLeague(leagues.createOrganization("Refresh Org"), "Refresh League", "PUBLIC");
        seasonId = leagues.createSeason(leagueId);
        homeTeamId = leagues.createTeam(seasonId, "Home");
        HttpGraphQlTester rostered = authenticatedTester("team-refresh-rostered");
        rosteredId = getCurrentUserId(rostered);
        leagues.addMember(leagueId, rostered, rosteredId);
        outsiderId = getCurrentUserId(authenticatedTester("team-refresh-outsider"));
    }

    @Test
    void aMemberAddedWhileTheRefreshWaits_isTakenOffAgain() throws Exception {
        rosterTheMemberOnTheLeagueTeam();
        Side home = scheduledHomeSide();

        refreshBehind(
                home, () -> teamInstanceRepository.addUserToTeamInstanceUncapped(home.teamInstanceId(), outsiderId));

        assertThat(rosterOf(home)).containsExactly(rosteredId);
    }

    @Test
    void aMemberAddedToAnEmptyTeamWhileTheRefreshWaits_isTakenOffAgain() throws Exception {
        Side home = scheduledHomeSide();

        refreshBehind(
                home, () -> teamInstanceRepository.addUserToTeamInstanceUncapped(home.teamInstanceId(), outsiderId));

        assertThat(rosterOf(home)).isEmpty();
    }

    @Test
    void aMemberRemovedWhileTheRefreshWaits_isPutBack() throws Exception {
        rosterTheMemberOnTheLeagueTeam();
        Side home = scheduledHomeSide();

        refreshBehind(home, () -> teamInstanceRepository.removeUserFromTeamInstance(home.teamInstanceId(), rosteredId));

        assertThat(rosterOf(home)).containsExactly(rosteredId);
    }

    private void refreshBehind(Side home, Runnable rosterWrite) throws Exception {
        long before = revisionOf(home);
        try (ExecutorService pool = Executors.newSingleThreadExecutor();
                GameRowLockGate gate = GameRowLockGate.holding(transactionManager, jdbc, "team instance", () -> {
                    teamInstanceRepository
                            .findWithLockAndRosterById(home.teamInstanceId())
                            .orElseThrow();
                    rosterWrite.run();
                })) {
            gate.hold();
            Future<String> refresh = pool.submit(() -> refresh(home));
            gate.awaitWaiters(1);
            gate.release();

            assertThat(refresh.get(WAITER_SECONDS, TimeUnit.SECONDS)).isEqualTo("RefreshTeamInstanceResponse");
        }
        assertThat(revisionOf(home)).isEqualTo(before + 1);
    }

    private void rosterTheMemberOnTheLeagueTeam() {
        leagues.addPlayerToTeam(homeTeamId, leagues.leaguePlayerId(leagueId, rosteredId));
    }

    private Side scheduledHomeSide() {
        String gameId =
                leagues.scheduleGame(leagueId, seasonId, homeTeamId, leagues.createTeam(seasonId, "Away"), "PUBLIC");
        return new Side(gameId, Long.valueOf(leagues.teamInstanceId(gameId, "Home")));
    }

    private String refresh(Side side) {
        return admin.document("""
                        mutation { refreshTeamInstanceFromTeam(input: { teamInstanceId: %d }) { __typename } }
                        """.formatted(side.teamInstanceId()))
                .execute()
                .path("refreshTeamInstanceFromTeam.__typename")
                .entity(String.class)
                .get();
    }

    private List<Long> rosterOf(Side side) {
        return jdbc.queryForList(
                "SELECT user_id FROM team_instance_members WHERE team_instance_id = ?",
                Long.class,
                side.teamInstanceId());
    }

    private long revisionOf(Side side) {
        return admin.document("query { game(id: %s) { revision } }".formatted(side.gameId()))
                .execute()
                .path("game.revision")
                .entity(Long.class)
                .get();
    }

    private record Side(String gameId, Long teamInstanceId) {}
}
