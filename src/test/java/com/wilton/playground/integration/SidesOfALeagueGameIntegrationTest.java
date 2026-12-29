package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;

class SidesOfALeagueGameIntegrationTest extends AbstractGameRecordingIntegrationTest {

    @Autowired
    private PlatformTransactionManager transactionManager;

    private Account admin;
    private LeagueTestFixtures leagues;
    private String leagueId;
    private String seasonId;
    private String homeTeamId;
    private String awayTeamId;

    @BeforeEach
    void setUpLeague() {
        admin = account("league-sides-admin");
        leagues = new LeagueTestFixtures(admin.tester());
        leagueId = leagues.createLeague(leagues.createOrganization("Sides Org"), "Sides League", "PUBLIC");
        seasonId = leagues.createSeason(leagueId);
        homeTeamId = leagues.createTeam(seasonId, "Home");
        awayTeamId = leagues.createTeam(seasonId, "Away");
    }

    @Nested
    class Refresh {

        @Test
        void takesOffWhoIsNotOnTheLeagueTeam_addsWhoIsNew_andTouchesNobodyElse() {
            Account staying = memberOfTheLeague("league-sides-staying");
            Account leaving = memberOfTheLeague("league-sides-leaving");
            Account joining = memberOfTheLeague("league-sides-joining");
            Account substitute = account("league-sides-substitute");
            putOnTheLeagueTeam(staying);
            putOnTheLeagueTeam(leaving);
            Long home = sidesOf(scheduledGame()).first();
            addToTheSide(home, "addUserToTeamInstance(input: { teamInstanceId: %d, userId: %d })", substitute.id());
            addToTheSide(home, "addGuestToTeamInstance(input: { teamInstanceId: %d, displayName: \"%s\" })", "Cy");
            leagues.removePlayerFromTeam(homeTeamId, leagues.leaguePlayerId(leagueId, leaving.id()));
            putOnTheLeagueTeam(joining);
            Map<String, Object> stayingBefore = rosters.memberRow(home, staying.id());
            List<Map<String, Object>> guestsBefore = rosters.guestRows(home);
            assertThat(guestsBefore).hasSize(1);

            refresh(home);

            assertThat(rosters.membersOfTeam(home)).containsExactlyInAnyOrder(staying.id(), joining.id());
            assertThat(rosters.memberRow(home, staying.id())).isEqualTo(stayingBefore);
            assertThat(rosters.guestRows(home)).isEqualTo(guestsBefore);
        }

        @Test
        void aSideThatIsAsItsTeam_isNotAnnounced() {
            putOnTheLeagueTeam(memberOfTheLeague("league-sides-staying"));
            String gameId = scheduledGame();
            long before = revisionOf(gameId);

            refresh(sidesOf(gameId).first());

            assertThat(revisionOf(gameId)).isEqualTo(before);
        }

        private void refresh(Long side) {
            assertThat(mutationTypename(
                            admin, "refreshTeamInstanceFromTeam(input: { teamInstanceId: %d })".formatted(side)))
                    .isEqualTo("RefreshTeamInstanceResponse");
        }

        private void addToTheSide(Long side, String call, Object whom) {
            assertThat(mutationTypename(admin, call.formatted(side, whom))).endsWith("Response");
        }

        private Account memberOfTheLeague(String sub) {
            Account account = account(sub);
            leagues.addMember(leagueId, account.tester(), account.id());
            return account;
        }

        private void putOnTheLeagueTeam(Account member) {
            leagues.addPlayerToTeam(homeTeamId, leagues.leaguePlayerId(leagueId, member.id()));
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void deletingTheSeason_leavesTheSidesOfAFinishedGame_emptiesTheirLinks_andTellsItsPages(boolean gameHasTheSeason) {
        String gameId = gameHasTheSeason ? scheduledGame() : scheduledGameWithoutASeason();
        for (String step : List.of("startGame", "endGame")) {
            assertThat(mutationTypename(admin, "%s(input: { id: %s })".formatted(step, gameId)))
                    .endsWith("Response");
        }
        List<Long> sides = rosters.sidesOf(Long.valueOf(gameId));
        assertThat(rosters.leagueTeamsIn(Long.valueOf(gameId)))
                .containsExactly(Long.valueOf(homeTeamId), Long.valueOf(awayTeamId));
        long before = revisionOf(gameId);

        assertThat(mutationTypename(admin, "deleteSeason(seasonId: %s)".formatted(seasonId)))
                .isEqualTo("DeleteSeasonResponse");

        assertThat(rosters.sidesOf(Long.valueOf(gameId))).isEqualTo(sides);
        assertThat(rosters.teamNamesOf(Long.valueOf(gameId))).containsExactly("Home", "Away");
        assertThat(rosters.leagueTeamsIn(Long.valueOf(gameId))).containsExactly(null, null);
        assertThat(revisionOf(gameId)).isEqualTo(before + 1);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void theSeasonIsDeletedWhileASideIsRefreshed_oneWaitsForTheOther(boolean refreshIsFirst) throws Exception {
        String gameId = scheduledGameWithoutASeason();
        Callable<String> refresh = () -> mutationTypename(
                admin,
                "refreshTeamInstanceFromTeam(input: { teamInstanceId: %d })"
                        .formatted(sidesOf(gameId).first()));
        Callable<String> deletion = () -> mutationTypename(admin, "deleteSeason(seasonId: %s)".formatted(seasonId));

        try (GameRowLockGate gate = GameRowLockGate.holding(
                transactionManager,
                jdbcTemplate,
                "game",
                () -> jdbcTemplate.queryForObject(
                        "SELECT id FROM game WHERE id = ? FOR UPDATE", Long.class, Long.valueOf(gameId)))) {
            if (refreshIsFirst) {
                assertThat(gate.runInQueueOrder(refresh, deletion))
                        .containsExactly("RefreshTeamInstanceResponse", "DeleteSeasonResponse");
            } else {
                assertThat(gate.runInQueueOrder(deletion, refresh))
                        .containsExactly("DeleteSeasonResponse", "TeamInstanceNotFoundError");
            }
        }

        assertThat(rosters.leagueTeamsIn(Long.valueOf(gameId))).containsExactly(null, null);
    }

    private String scheduledGame() {
        return leagues.scheduleGame(leagueId, seasonId, homeTeamId, awayTeamId, "PUBLIC");
    }

    private String scheduledGameWithoutASeason() {
        Map<String, Object> created = mutation(
                admin,
                "createScheduledGame(input: { leagueId: %s, homeTeamId: %s, awayTeamId: %s, localStart: \"%s\", visibility: PUBLIC })"
                        .formatted(
                                leagueId,
                                homeTeamId,
                                awayTeamId,
                                LeagueTestFixtures.newYorkClockTime(
                                        Instant.now().plus(3, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS))),
                "... on CreateScheduledGameResponse { game { id } }");
        assertThat(created).containsEntry("__typename", "CreateScheduledGameResponse");
        return (String) map(created.get("game")).get("id");
    }

    private long revisionOf(String gameId) {
        return admin.tester()
                .document("query { game(id: %s) { revision } }".formatted(gameId))
                .execute()
                .path("game.revision")
                .entity(Long.class)
                .get();
    }
}
