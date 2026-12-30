package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class SidesOfAGameIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private Account owner;

    @BeforeEach
    void setUpOwner() {
        owner = account("sides-owner");
    }

    @Test
    void scheduledGame_homeTeamComesFirst_onTheGamePageAndInTheCalendar_evenWithTheHigherId() {
        LeagueTestFixtures leagues = new LeagueTestFixtures(owner.tester());
        String leagueId = leagues.createLeague(leagues.createOrganization("Sides Org"), "Sides", "PUBLIC");
        String seasonId = leagues.createSeason(leagueId);
        String gameId = leagues.scheduleGame(
                leagueId,
                seasonId,
                leagues.createTeam(seasonId, "Home"),
                leagues.createTeam(seasonId, "Away"),
                "PUBLIC");
        giveLowerIdToTheSecondSide(gameId);

        assertThat(teamNames(gameId)).containsExactly("Home", "Away");
        assertThat(http("GET", CalendarFeedUrls.leagueFeedPath(owner.tester(), leagueId))
                        .body())
                .contains("\r\nSUMMARY:Home vs Away — Basketball\r\n");
    }

    @Test
    void loggedSingles_keepTheOrderTheyWereEntered() {
        String gameId = logTennisSingles(owner, me(), guest("Di"), false);
        giveLowerIdToTheSecondSide(gameId);

        List<Map<String, Object>> sides = owner.tester()
                .document(RosterQueries.ofGame(gameId, RosterQueries.ATHLETES))
                .execute()
                .path("game.sides")
                .entityList(MAP)
                .get();
        assertThat(sides).hasSize(2);
        assertThat(userIdsOf(sides.getFirst())).containsExactly(owner.id().toString());
        assertThat(guestNamesOf(sides.getLast())).containsExactly("Di");
    }

    @Test
    void plannedTeams_comeInTheOrderTheyWereAdded_andATeamAddedAfterARemovalComesLast() {
        Sides sides = plannedTeams(owner, "basketball", "{ format: FIVE_ON_FIVE }", "PUBLIC");
        giveLowerIdToTheSecondSide(sides.gameId());
        assertThat(teamNames(sides.gameId())).containsExactly("Home", "Away");

        assertThat(mutationTypename(owner, RosterMutations.removeSide(sides.first())))
                .isEqualTo(RosterMutations.SIDE_REMOVED);
        assertThat(mutationTypename(owner, RosterMutations.addSide(sides.gameId(), "Late")))
                .isEqualTo(RosterMutations.SIDE_ADDED);

        assertThat(teamNames(sides.gameId())).containsExactly("Away", "Late");
    }

    private void giveLowerIdToTheSecondSide(String gameId) {
        assertThat(rosters.giveLowerIdToTheSecondSide(Long.valueOf(gameId))).isEqualTo(1);
    }

    private List<String> teamNames(String gameId) {
        return owner.tester()
                .document(RosterQueries.ofGame(gameId, RosterQueries.TEAM_NAMES))
                .execute()
                .path("game.sides[*].name")
                .entityList(String.class)
                .get();
    }
}
