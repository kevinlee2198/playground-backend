package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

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
            assertAdded(rosters.addToTeam(home, substitute.id()));
            assertAdded(rosters.addGuestToTeam(home, "Cy"));
            leagues.removePlayerFromTeam(homeTeamId, leagues.memberId(leagueId, leaving.id()));
            putOnTheLeagueTeam(joining);
            Map<String, Object> stayingBefore = rosters.memberRow(home, staying.id());
            List<Map<String, Object>> guestsBefore = rosters.guestRows(home);
            assertThat(guestsBefore).hasSize(1);
            Long placeOfStaying = rosters.placeOn(home, staying.id());
            rosters.enterAssists(placeOfStaying, 2);

            refresh(home);

            assertThat(jdbcTemplate.queryForList("SELECT athlete_id FROM basketball_stats", Long.class))
                    .containsExactly(placeOfStaying);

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
            assertThat(mutationTypename(admin, RosterMutations.refreshSide(side)))
                    .isEqualTo("RefreshSideResponse");
        }

        private void assertAdded(String call) {
            assertThat(mutationTypename(admin, call)).isEqualTo(RosterMutations.ATHLETE_ADDED);
        }

        private Account memberOfTheLeague(String sub) {
            Account account = account(sub);
            leagues.addMember(leagueId, account.tester(), account.id());
            return account;
        }

        private void putOnTheLeagueTeam(Account member) {
            leagues.addPlayerToTeam(homeTeamId, leagues.memberId(leagueId, member.id()));
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void theSeasonIsDeletedWhileASideIsRefreshed_oneWaitsForTheOther(boolean refreshIsFirst) throws Exception {
        String gameId = scheduledGame();
        Callable<String> refresh = () -> mutationTypename(
                admin, RosterMutations.refreshSide(sidesOf(gameId).first()));
        Callable<String> deletion = () -> mutationTypename(admin, "deleteSeason(seasonId: %s)".formatted(seasonId));

        try (GameRowLockGate gate = GameRowLockGate.holding(
                transactionManager,
                jdbcTemplate,
                "game",
                () -> jdbcTemplate.queryForObject(
                        "SELECT id FROM game WHERE id = ? FOR UPDATE", Long.class, Long.valueOf(gameId)))) {
            if (refreshIsFirst) {
                assertThat(gate.runInQueueOrder(refresh, deletion))
                        .containsExactly("RefreshSideResponse", "DeleteSeasonResponse");
            } else {
                assertThat(gate.runInQueueOrder(deletion, refresh))
                        .containsExactly("DeleteSeasonResponse", "RefusedError");
            }
        }

        assertThat(rosters.sidesOf(Long.valueOf(gameId))).isEmpty();
    }

    private String scheduledGame() {
        return leagues.scheduleGame(seasonId, homeTeamId, awayTeamId, "PUBLIC");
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
