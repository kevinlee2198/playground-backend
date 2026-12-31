package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class DivisionGamesIntegrationTest extends AbstractFollowIntegrationTest {

    private Account admin;
    private LeagueTestFixtures leagues;
    private String leagueId;
    private String seasonId;
    private String monday;
    private String tuesday;
    private String reds;
    private String blues;
    private String greens;
    private String withoutDivision;

    @BeforeEach
    void aSeasonOfTwoDivisions() {
        admin = account("division-games-admin");
        leagues = new LeagueTestFixtures(admin.tester());
        leagueId = leagues.createLeague(leagues.createOrganization("Metro"), "Hoops", "PUBLIC");
        seasonId = leagues.createSeason(leagueId);
        monday = leagues.createDivision(seasonId, "Monday");
        tuesday = leagues.createDivision(seasonId, "Tuesday");
        reds = teamIn(monday, "Reds");
        blues = teamIn(monday, "Blues");
        greens = teamIn(tuesday, "Greens");
        withoutDivision = leagues.createTeam(seasonId, "Yellows");
    }

    @Test
    void aGame_isInTheListOfEachDivisionThatOneOfItsTeamsStandsIn() {
        String inside = schedule(reds, blues, "PUBLIC");
        String between = schedule(blues, greens, "PUBLIC");
        String outside = schedule(withoutDivision, leagues.createTeam(seasonId, "Whites"), "PUBLIC");

        assertThat(games(admin.tester(), "divisionId: " + monday)).containsExactlyInAnyOrder(inside, between);
        assertThat(games(admin.tester(), "divisionId: " + tuesday)).containsExactly(between);
        assertThat(games(admin.tester(), "divisionId: null")).containsExactlyInAnyOrder(inside, between, outside);
    }

    @Test
    void theOtherFilters_narrowADivisionsGamesFurther() {
        String between = schedule(blues, greens, "PUBLIC");
        schedule(reds, blues, "PUBLIC");
        schedule(greens, withoutDivision, "PUBLIC");

        assertThat(games(admin.tester(), "divisionId: %s, leagueTeamId: %s".formatted(tuesday, blues)))
                .containsExactly(between);
        assertThat(games(admin.tester(), "divisionId: %s, statuses: [COMPLETE]".formatted(tuesday)))
                .isEmpty();
    }

    @Test
    void aDivisionWithoutTeams_orOfAnotherSeason_hasNoGamesHere() {
        schedule(reds, blues, "PUBLIC");
        String anotherSeason = leagues.createSeason(leagueId, "Autumn");
        String elsewhere = leagues.createDivision(anotherSeason, "Monday");
        String redsOfAnotherSeason = leagues.createTeam(anotherSeason, "Reds");
        LeagueTestFixtures.putInDivision(jdbcTemplate, redsOfAnotherSeason, elsewhere);
        leagues.scheduleGame(anotherSeason, redsOfAnotherSeason, leagues.createTeam(anotherSeason, "Blues"), "PUBLIC");

        assertThat(games(admin.tester(), "divisionId: " + elsewhere)).isEmpty();
        assertThat(games(admin.tester(), "divisionId: " + leagues.createDivision(seasonId, "Empty")))
                .isEmpty();
        assertThat(games(admin.tester(), "divisionId: 999999999")).isEmpty();
    }

    @Test
    void theGamesOfAnArchivedTeam_stayInItsDivision() {
        String game = schedule(greens, withoutDivision, "PUBLIC");
        assertThat(mutation(admin, "deleteLeagueTeam(teamId: %s)".formatted(greens), ""))
                .containsEntry("__typename", "ArchivedLeagueTeamResponse");

        assertThat(games(admin.tester(), "divisionId: " + tuesday)).containsExactly(game);
    }

    @Test
    void aDivision_opensNoGameThatTheViewerMayNotSee() {
        String open = schedule(reds, blues, "PUBLIC");
        String hidden = schedule(reds, greens, "PRIVATE");

        assertThat(games(admin.tester(), "divisionId: " + monday)).containsExactlyInAnyOrder(open, hidden);
        assertThat(games(account("division-games-stranger").tester(), "divisionId: " + monday))
                .containsExactly(open);
        assertThat(games(graphQlTester, "divisionId: " + monday)).containsExactly(open);
    }

    @Test
    void aSide_namesItsTeamAndTheTeamsDivision_andNoneInAGameOutsideALeague() {
        String game = schedule(blues, withoutDivision, "PUBLIC");
        String pickup = createPublicBasketballGameAndGetId(admin.tester());
        assertThat(mutation(admin, RosterMutations.addSide(pickup, "Reds"), ""))
                .containsEntry("__typename", "AddSideResponse");
        Map<String, Object> teamOfNone = new HashMap<>();
        teamOfNone.put("id", withoutDivision);
        teamOfNone.put("division", null);

        assertThat(teamsOf(graphQlTester, game))
                .containsExactlyInAnyOrder(Map.of("id", blues, "division", Map.of("id", monday)), teamOfNone);
        assertThat(teamsOf(admin.tester(), pickup)).isNotEmpty().containsOnlyNulls();
    }

    @Test
    void aPageOfTwentyGames_isReadInAsManyStatementsAsOne() {
        List<String> teams = List.of(reds, greens, blues, withoutDivision);
        for (int game = 0; game < 20; game++) {
            schedule(teams.get(game % 4), teams.get((game + 1) % 4), "PUBLIC");
        }

        StatementCounter.Statements forOne = statementsOfAPageOf(1);
        StatementCounter.Statements forTwenty = statementsOfAPageOf(20);

        assertThat(forTwenty.count()).as("%s", forTwenty).isEqualTo(forOne.count());
    }

    private StatementCounter.Statements statementsOfAPageOf(int size) {
        return StatementCounter.preparedStatements(() -> assertThat(admin.tester()
                        .document(
                                "{ league(idOrSlug: %s) { season(id: %s) { games(first: %d) { edges { node { sides { leagueTeam { id division { name } } } } } } } } }"
                                        .formatted(leagueId, seasonId, size))
                        .execute()
                        .path("league.season.games.edges")
                        .entityList(Object.class)
                        .get())
                .hasSize(size));
    }

    private String teamIn(String divisionId, String name) {
        String team = leagues.createTeam(seasonId, name);
        LeagueTestFixtures.putInDivision(jdbcTemplate, team, divisionId);
        return team;
    }

    private String schedule(String home, String away, String visibility) {
        return leagues.scheduleGame(seasonId, home, away, visibility);
    }

    private List<String> games(HttpGraphQlTester viewer, String filter) {
        return viewer.document(
                        "{ league(idOrSlug: %s) { season(id: %s) { games(first: 10, filter: { %s }) { edges { node { id } } } } } }"
                                .formatted(leagueId, seasonId, filter))
                .execute()
                .path("league.season.games.edges[*].node.id")
                .entityList(String.class)
                .get();
    }

    private static List<Object> teamsOf(HttpGraphQlTester viewer, String gameId) {
        return viewer.document("{ game(id: %s) { sides { leagueTeam { id division { id } } } } }".formatted(gameId))
                .execute()
                .path("game.sides[*].leagueTeam")
                .entityList(Object.class)
                .get();
    }
}
