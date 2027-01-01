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
}
