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
            assertAdded(rosters.addToTeam(home, substitute.id()));
            assertAdded(rosters.addGuestToTeam(home, "Cy"));
            leagues.removePlayerFromTeam(homeTeamId, leagues.memberId(leagueId, leaving.id()));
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

        private void assertAdded(String call) {
            assertThat(mutationTypename(admin, call)).isEqualTo(RosterMutations.ATHLETE_ADDED);
        }
    }

    @Nested
    class RefreshOfAGameWithNumbers {

        private Account leftTheLeagueTeam;
        private Sides sides;

        @BeforeEach
        void somebodyInTheGame_isNoLongerOnTheLeagueTeam() {
            leftTheLeagueTeam = memberOfTheLeague("league-sides-left");
            putOnTheLeagueTeam(leftTheLeagueTeam);
            sides = sidesOf(gameThatHasStarted());
            leagues.removePlayerFromTeam(homeTeamId, leagues.memberId(leagueId, leftTheLeagueTeam.id()));
        }

        @Test
        void theirNumbers_areNotDeleted() {
            rosters.enterAssists(placeOfWhoLeftTheTeam(), 2);

            assertRefusedAndNothingLost();
        }

        @Test
        void theNumbersOfSomebodyOnTheOtherSide_refuseItToo() {
            Account opponent = account("league-sides-opponent");
            rosters.putOnTeam(opponent.id(), sides.second());
            rosters.enterAssists(rosters.placeOn(sides.second(), opponent.id()), 2);

            assertRefusedAndNothingLost();
        }

        @Test
        void theNumbersOfSomebodyWhoSaidTheyCannotCome_areNotDeleted() {
            rosters.enterAssists(placeOfWhoLeftTheTeam(), 2);
            rosters.sayOut(leftTheLeagueTeam.id(), Long.valueOf(sides.gameId()));

            assertRefusedAndNothingLost();
        }

        @Test
        void reopeningTakesTheResultAway_andTheNumbersAreStillNotDeleted() {
            report(sides);
            assertThat(saveAssists("2")).isEqualTo(StatsTestClient.SAVED);
            reopen(sides);

            assertRefusedAndNothingLost();
        }

        @Test
        void onceTheNumbersAreCleared_itWorksAgain() {
            report(sides);
            assertThat(saveAssists("2")).isEqualTo(StatsTestClient.SAVED);
            assertRefusedAndNothingLost();
            assertThat(saveAssists("null")).isEqualTo(StatsTestClient.SAVED);
            assertThat(numbers()).hasSize(1);

            refresh(sides.first());

            assertThat(rosters.membersOfTeam(sides.first())).isEmpty();
        }

        @ParameterizedTest
        @ValueSource(booleans = {true, false})
        void numbersAreSavedAtTheSameTime_theSecondOfTheTwoIsRefused(boolean theSaveIsFirst) throws Exception {
            report(sides);
            Callable<String> save = () -> saveAssists("2");
            Callable<String> refresh = () -> mutationTypename(admin, RosterMutations.refreshSide(sides.first()));

            try (GameRowLockGate gate = GameRowLockGate.holding(
                    transactionManager, jdbcTemplate, "game", () -> rosters.lockGameOf(sides.first()))) {
                if (theSaveIsFirst) {
                    assertThat(gate.runInQueueOrder(save, refresh))
                            .containsExactly(StatsTestClient.SAVED, StatsTestClient.REFUSED);
                } else {
                    assertThat(gate.runInQueueOrder(refresh, save))
                            .containsExactly("RefreshSideResponse", StatsTestClient.REFUSED);
                }
            }

            assertThat(numbers()).hasSize(theSaveIsFirst ? 1 : 0);
            assertThat(rosters.membersOfTeam(sides.first())).hasSize(theSaveIsFirst ? 1 : 0);
        }

        private void assertRefusedAndNothingLost() {
            List<Map<String, Object>> numbersBefore = numbers();
            List<Long> placesBefore = rosters.placesOn(sides.first());

            assertRefused(admin, RosterMutations.refreshSide(sides.first()));

            assertThat(numbers()).isEqualTo(numbersBefore).hasSize(1);
            assertThat(rosters.placesOn(sides.first()))
                    .isEqualTo(placesBefore)
                    .containsExactly(placeOfWhoLeftTheTeam());
        }

        private Long placeOfWhoLeftTheTeam() {
            return rosters.placeOn(sides.first(), leftTheLeagueTeam.id());
        }

        private String saveAssists(String assists) {
            return StatsTestClient.outcome(StatsTestClient.save(
                    admin.tester(),
                    StatsMutation.BASKETBALL,
                    sides.gameId(),
                    "id",
                    StatsTestClient.row(placeOfWhoLeftTheTeam(), "assists: " + assists)));
        }

        private List<Map<String, Object>> numbers() {
            return rosters.statsIn("basketball_stats", sides.gameId());
        }
    }

    @Nested
    class LeavingOnceTheGameHasBegun {

        private Account athlete;
        private Sides sides;

        @BeforeEach
        void anAthleteInAGameThatHasBegun() {
            athlete = memberOfTheLeague("league-sides-athlete");
            putOnTheLeagueTeam(athlete);
            sides = sidesOf(gameThatHasStarted());
        }

        @Test
        void aReopenedResult_doesNotLetTheAthleteLeave_butAnAdministratorTakesThemOff() {
            report(sides);
            reopen(sides);

            assertThat(mayLeave(athlete)).isFalse();
            assertRefused(athlete, rosters.takeOff(sides.first(), athlete.id()));
            assertThat(rosters.membersOfTeam(sides.first())).containsExactly(athlete.id());

            assertThat(mutationTypename(admin, rosters.takeOff(sides.first(), athlete.id())))
                    .isEqualTo(RosterMutations.ATHLETES_REMOVED);
        }

        @Test
        void sayingTheyCannotCome_isRefused_andTheirNumbersStay() {
            rosters.enterAssists(placeOfTheAthlete(), 2);

            assertRefused(athlete, RosterMutations.sayCannot(sides.gameId()));

            assertThat(rosters.membersOfTeam(sides.first())).containsExactly(athlete.id());
            assertThat(rosters.statsIn("basketball_stats", sides.gameId())).hasSize(1);
        }

        @Test
        void whoTookThemselvesOffBeforeTheStart_keepsTheirNumbers_andGetsNoNewOnes() {
            sides = sidesOf(scheduledGame());
            Long place = placeOfTheAthlete();
            rosters.enterAssists(place, 2);
            List<Map<String, Object>> before = rosters.statsIn("basketball_stats", sides.gameId());

            assertThat(mutationTypename(athlete, rosters.takeOff(sides.first(), athlete.id())))
                    .isEqualTo(RosterMutations.ATHLETES_REMOVED);
            assertThat(mutationTypename(admin, "startGame(input: { id: %s })".formatted(sides.gameId())))
                    .isEqualTo("StartGameResponse");

            assertThat(placeOfTheAthlete()).isEqualTo(place);
            assertRefused(
                    admin,
                    StatsTestClient.call(
                            StatsMutation.BASKETBALL, sides.gameId(), StatsTestClient.row(place, "assists: 5")));
            assertThat(rosters.statsIn("basketball_stats", sides.gameId())).isEqualTo(before);
        }

        private Long placeOfTheAthlete() {
            return rosters.placeOn(sides.first(), athlete.id());
        }

        @Test
        void anAdministratorWhoPlays_stillTakesThemselvesOff() {
            assertThat(mutationTypename(admin, rosters.addToTeam(sides.first(), admin.id())))
                    .isEqualTo(RosterMutations.ATHLETE_ADDED);

            assertThat(mayLeave(admin)).isFalse();
            assertThat(mutationTypename(admin, rosters.takeOff(sides.first(), admin.id())))
                    .isEqualTo(RosterMutations.ATHLETES_REMOVED);
        }

        @ParameterizedTest
        @ValueSource(booleans = {true, false})
        void theGameIsStartedWhileTheAthleteLeaves_onlyWhoWasFirstLeaves(boolean theStartIsFirst) throws Exception {
            sides = sidesOf(scheduledGame());
            Callable<String> start =
                    () -> mutationTypename(admin, "startGame(input: { id: %s })".formatted(sides.gameId()));
            Callable<String> leave = () -> mutationTypename(athlete, rosters.takeOff(sides.first(), athlete.id()));

            try (GameRowLockGate gate = GameRowLockGate.holding(
                    transactionManager, jdbcTemplate, "game", () -> rosters.lockGameOf(sides.first()))) {
                if (theStartIsFirst) {
                    assertThat(gate.runInQueueOrder(start, leave)).containsExactly("StartGameResponse", "RefusedError");
                } else {
                    assertThat(gate.runInQueueOrder(leave, start))
                            .containsExactly(RosterMutations.ATHLETES_REMOVED, "StartGameResponse");
                }
            }

            assertThat(rosters.membersOfTeam(sides.first())).hasSize(theStartIsFirst ? 1 : 0);
        }

        private boolean mayLeave(Account account) {
            return (boolean) field(
                            body(account, "query { game(id: %s) { can(action: LEAVE) } }".formatted(sides.gameId())),
                            "game")
                    .get("can");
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

    private void refresh(Long side) {
        assertThat(mutationTypename(admin, RosterMutations.refreshSide(side))).isEqualTo("RefreshSideResponse");
    }

    private Account memberOfTheLeague(String sub) {
        Account account = account(sub);
        leagues.addMember(leagueId, account.tester(), account.id());
        return account;
    }

    private void putOnTheLeagueTeam(Account member) {
        leagues.addPlayerToTeam(homeTeamId, leagues.memberId(leagueId, member.id()));
    }

    private void report(Sides sides) {
        Account reporter = memberOfTheLeague("league-sides-reporter");
        leagues.addPlayerToTeam(awayTeamId, leagues.memberId(leagueId, reporter.id()));
        assertThat(mutationTypename(
                        reporter, LeagueTestFixtures.report(sides.gameId(), sides.first(), 3, sides.second(), 1)))
                .isEqualTo("ReportGameResultResponse");
    }

    private void reopen(Sides sides) {
        assertThat(mutationTypename(admin, LeagueTestFixtures.reopen(sides.gameId())))
                .isEqualTo("ReopenGameResultResponse");
    }

    private String scheduledGame() {
        return leagues.scheduleGame(seasonId, homeTeamId, awayTeamId, "PUBLIC");
    }

    private String gameThatHasStarted() {
        return leagues.scheduleGame(
                seasonId,
                homeTeamId,
                awayTeamId,
                "PUBLIC",
                Instant.now().minus(1, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS));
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
