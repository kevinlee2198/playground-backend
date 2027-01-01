package com.wilton.playground.integration;

import static com.wilton.playground.integration.StatsTestClient.REFUSED;
import static com.wilton.playground.integration.StatsTestClient.SAVED;
import static com.wilton.playground.integration.StatsTestClient.outcome;
import static com.wilton.playground.integration.StatsTestClient.saveAssists;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class TheScorekeeperIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private Account admin;
    private Account scorekeeper;
    private Account homePlayer;
    private Account awayPlayer;
    private Account newcomer;
    private LeagueTestFixtures leagues;
    private String leagueId;
    private String seasonId;
    private String homeId;
    private String awayId;
    private String gameId;
    private String homeSideId;
    private String awaySideId;

    @BeforeEach
    void aLeagueWithAScorekeeper_whereOnlyOrganizersEnterNumbers() {
        admin = account("keeper-admin");
        scorekeeper = account("keeper-scorekeeper");
        homePlayer = account("keeper-home-player");
        awayPlayer = account("keeper-away-player");
        newcomer = account("keeper-newcomer");
        leagues = new LeagueTestFixtures(admin.tester());
        leagueId = leagues.createLeague(leagues.createOrganization("Keeper Org"), "Keeper League", "PUBLIC");
        seasonId = leagues.createSeason(leagueId);
        homeId = leagues.createTeam(seasonId, "Home");
        awayId = leagues.createTeam(seasonId, "Away");
        for (Account member : List.of(scorekeeper, homePlayer, awayPlayer, newcomer)) {
            leagues.addMember(leagueId, member.tester(), member.id());
        }
        leagues.changeRole(leagueId, scorekeeper.id(), "SCOREKEEPER");
        playsFor(homePlayer, homeId);
        playsFor(awayPlayer, awayId);
        change(admin, "updateLeague(input: { leagueId: %s, statEntryMode: MANAGER_ONLY })".formatted(leagueId));
        gameId = leagues.scheduleGameThatHasBegun(seasonId, homeId, awayId, "PUBLIC");
        homeSideId = leagues.sideId(gameId, "Home");
        awaySideId = leagues.sideId(gameId, "Away");
    }

    @Test
    void startsAndEndsAGameTheyDoNotPlayIn() {
        assertDoes("START", start());
        assertDoes("END", end());
    }

    @Test
    void entersNumbersForBothTeams_alsoOnceTheResultIsConfirmed() {
        change(scorekeeper, start());
        assertEntersNumbersForBothTeams();

        change(admin, report());
        assertEntersNumbersForBothTeams();
    }

    @Test
    void setsTheResult_orConfirmsWhatATeamSent() {
        assertThat(can(scorekeeper, "SETTLE_RESULT")).isTrue();
        assertDoes("REPORT_RESULT", report());
        change(admin, LeagueTestFixtures.reopen(gameId));

        change(homePlayer, report());
        assertDoes("CONFIRM_RESULT", confirm());
        assertMayNot(scorekeeper, "REPORT_RESULT", LeagueTestFixtures.report(gameId, homeSideId, 4, awaySideId, 1));
    }

    @Test
    void whoPlaysForATeam_sendsItsScore_andDoesNotConfirmIt() {
        playsFor(scorekeeper, homeId);

        assertThat(can(scorekeeper, "SETTLE_RESULT")).isFalse();
        assertDoes("REPORT_RESULT", report());
        assertMayNot(scorekeeper, "CONFIRM_RESULT", confirm());
        change(admin, LeagueTestFixtures.reopen(gameId));
        assertDoes("START", start());
    }

    @Test
    void doesNothingElseToAGame() {
        Map<String, String> mutationsByAction = Map.of(
                "UPDATE", "updateGame(input: { id: %s, description: \"Later\" })".formatted(gameId),
                "SET_VISIBILITY", "updateGame(input: { id: %s, visibility: PRIVATE })".formatted(gameId),
                "CANCEL", "cancelGame(input: { gameId: %s })".formatted(gameId),
                "DELETE", "deleteGame(input: { id: %s })".formatted(gameId),
                "INVITE", "sendGameInvitations(input: { gameId: %s, userIds: [%d] })".formatted(gameId, newcomer.id()),
                "ADD_PARTICIPANTS", RosterMutations.addToTeam(gameId, homeSideId, newcomer.id()),
                "FORFEIT", LeagueTestFixtures.forfeit(gameId, homeSideId));
        mutationsByAction.forEach((action, mutation) -> assertMayNot(scorekeeper, action, mutation));
        change(homePlayer, report());
        assertMayNot(scorekeeper, "DISPUTE_RESULT", LeagueTestFixtures.dispute(gameId));
        assertMayNot(scorekeeper, "WITHDRAW_RESULT", LeagueTestFixtures.withdraw(gameId));
        change(admin, confirm());
        assertMayNot(scorekeeper, "REOPEN_RESULT", LeagueTestFixtures.reopen(gameId));
    }

    @Test
    void ofAnotherLeague_orOnceTheyAreNoLongerScorekeeper_theyDoNothing() {
        Account ofAnotherLeague = account("keeper-elsewhere");
        String otherLeague = leagues.createLeague(leagues.createOrganization("Other Org"), "Other League", "PUBLIC");
        leagues.addMember(otherLeague, ofAnotherLeague.tester(), ofAnotherLeague.id());
        leagues.changeRole(otherLeague, ofAnotherLeague.id(), "SCOREKEEPER");
        Account former = scorekeeper;
        leagues.changeRole(leagueId, former.id(), "MEMBER");

        for (Account person : List.of(ofAnotherLeague, former)) {
            assertMayNot(person, "START", start());
            assertMayNot(person, "REPORT_RESULT", report());
        }
        change(admin, start());
        for (Account person : List.of(ofAnotherLeague, former)) {
            assertMayNot(person, "END", end());
        }
        change(homePlayer, report());
        for (Account person : List.of(ofAnotherLeague, former)) {
            assertMayNot(person, "CONFIRM_RESULT", confirm());
            assertThat(can(person, "ENTER_STATS")).isFalse();
            assertThat(entersNumbers(person, homePlayer)).isEqualTo(REFUSED);
        }
    }

    private void assertEntersNumbersForBothTeams() {
        assertThat(can(scorekeeper, "ENTER_STATS")).isTrue();
        assertThat(entersNumbers(scorekeeper, homePlayer)).isEqualTo(SAVED);
        assertThat(entersNumbers(scorekeeper, awayPlayer)).isEqualTo(SAVED);
    }

    private String entersNumbers(Account saver, Account athlete) {
        return outcome(saveAssists(saver.tester(), rosters.placeOf(gameId, athlete.id()), gameId, 3));
    }

    private void assertDoes(String action, String mutation) {
        assertThat(can(scorekeeper, action)).as("the button of %s", action).isTrue();
        change(scorekeeper, mutation);
    }

    private void assertMayNot(Account person, String action, String mutation) {
        assertThat(can(person, action)).as("the button of %s", action).isFalse();
        assertThat(mutationTypename(person, mutation))
                .as("the act of %s", action)
                .endsWith("Error");
    }

    private boolean can(Account person, String action) {
        return (boolean) field(body(person, "{ game(id: %s) { can(action: %s) } }".formatted(gameId, action)), "game")
                .get("can");
    }

    private void playsFor(Account person, String teamId) {
        leagues.addPlayerToTeam(teamId, leagues.memberId(leagueId, person.id()));
    }

    private String start() {
        return "startGame(input: { id: %s })".formatted(gameId);
    }

    private String end() {
        return "endGame(input: { id: %s })".formatted(gameId);
    }

    private String report() {
        return LeagueTestFixtures.report(gameId, homeSideId, 3, awaySideId, 1);
    }

    private String confirm() {
        return LeagueTestFixtures.confirm(gameId, homeSideId, 3, awaySideId, 1);
    }

    private static void change(Account caller, String call) {
        assertThat(mutationTypename(caller, call)).endsWith("Response");
    }
}
