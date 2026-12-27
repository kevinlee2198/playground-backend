package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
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
        giveLowerIdToTheSecondSide("team_instance", gameId);

        assertThat(teamNames(gameId, "first: 10")).containsExactly("Home", "Away");
        assertThat(teamNames(gameId, "first: 1, after: \"%s\"".formatted(cursorOfTheFirstSide(gameId))))
                .containsExactly("Away");
        assertThat(http("GET", CalendarFeedUrls.leagueFeedPath(owner.tester(), leagueId))
                        .body())
                .contains("\r\nSUMMARY:Home vs Away — Basketball\r\n");
    }

    @Test
    void loggedSingles_keepTheOrderTheyWereEntered() {
        String gameId = logTennisSingles(owner, me(), guest("Di"), false);
        giveLowerIdToTheSecondSide("individual_participant", gameId);

        List<String> types = owner.tester()
                .document("""
                        query { game(id: %s) { participants(first: 10) { edges { node {
                          ... on IndividualParticipant { participant { __typename } }
                        } } } } }
                        """.formatted(gameId))
                .execute()
                .path("game.participants.edges[*].node.participant.__typename")
                .entityList(String.class)
                .get();
        assertThat(types).containsExactly("User", "GuestParticipant");
    }

    @Test
    void plannedTeams_comeInTheOrderTheyWereAdded_andATeamAddedAfterARemovalComesLast() {
        Sides sides = plannedTeams(owner, "basketball", "{ format: FIVE_ON_FIVE }", "PUBLIC");
        giveLowerIdToTheSecondSide("team_instance", sides.gameId());
        assertThat(teamNames(sides.gameId(), "first: 10")).containsExactly("Home", "Away");

        assertThat(mutationTypename(
                        owner, "removeGameParticipant(input: { teamInstance: { id: %d } })".formatted(sides.first())))
                .isEqualTo("RemoveGameParticipantResponse");
        assertThat(mutationTypename(
                        owner,
                        "addGameParticipant(input: { teamInstance: { requestId: \"%s\", gameId: %s, name: \"Late\" } })"
                                .formatted(UUID.randomUUID(), sides.gameId())))
                .isEqualTo("AddGameParticipantResponse");

        assertThat(teamNames(sides.gameId(), "first: 10")).containsExactly("Away", "Late");
    }

    private void giveLowerIdToTheSecondSide(String table, String gameId) {
        int moved = jdbcTemplate.update(
                "UPDATE " + table + " SET id = -id WHERE game_id = ? AND side_number = 2", Long.valueOf(gameId));
        assertThat(moved).isEqualTo(1);
    }

    private List<String> teamNames(String gameId, String page) {
        return owner.tester()
                .document("""
                        query { game(id: %s) { participants(%s) { edges { node { ... on TeamInstance { name } } } } } }
                        """.formatted(gameId, page))
                .execute()
                .path("game.participants.edges[*].node.name")
                .entityList(String.class)
                .get();
    }

    private String cursorOfTheFirstSide(String gameId) {
        return owner.tester()
                .document("query { game(id: %s) { participants(first: 1) { pageInfo { endCursor } } } }"
                        .formatted(gameId))
                .execute()
                .path("game.participants.pageInfo.endCursor")
                .entity(String.class)
                .get();
    }
}
