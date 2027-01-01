package com.wilton.playground.integration;

import static com.wilton.playground.integration.LeagueTestFixtures.putInDivision;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class SeasonTablesIntegrationTest extends AbstractFollowIntegrationTest {

    private static final String BASKETBALL = "basketball: { format: FIVE_ON_FIVE, periods: 4 }";

    private Account admin;
    private LeagueTestFixtures leagues;
    private String leagueId;
    private String seasonId;

    @BeforeEach
    void anAdmin() {
        admin = account("season-tables-admin");
        leagues = new LeagueTestFixtures(admin.tester());
        aSeasonOf(BASKETBALL);
    }

    @Test
    void aSeasonWithoutDivisions_hasOneTableWithoutAName_alsoBeforeItsFirstTeam() {
        assertThat(tables()).containsExactly("none: []");

        play(leagues.createTeam(seasonId, "Reds"), 70, leagues.createTeam(seasonId, "Blues"), 60);

        assertThat(tables()).containsExactly("none: [1 Reds 1-0-0 70:60, 2 Blues 0-1-0 60:70]");
    }

    @Test
    void divisions_standInTheirOrder_anEmptyOneToo_andTeamsInNoneLast() {
        String whites = leagues.createTeam(seasonId, "Whites");
        String tuesday = leagues.createDivision(seasonId, "Tuesday");
        leagues.createDivision(seasonId, "Monday");
        teamIn(tuesday, "Reds");

        assertThat(tables()).containsExactly("Tuesday: [1 Reds 0-0-0 0:0]", "Monday: []", "none: [1 Whites 0-0-0 0:0]");

        putInDivision(jdbcTemplate, whites, tuesday);
        assertThat(tables()).containsExactly("Tuesday: [1 Reds 0-0-0 0:0, 1 Whites 0-0-0 0:0]", "Monday: []");
    }

    @Test
    void aGameBetweenTwoDivisions_countsInBoth_andAMovedTeamTakesItsGamesAlong() {
        String monday = leagues.createDivision(seasonId, "Monday");
        String tuesday = leagues.createDivision(seasonId, "Tuesday");
        String reds = teamIn(monday, "Reds");
        String blues = teamIn(tuesday, "Blues");
        String greens = teamIn(monday, "Greens");
        play(reds, 70, blues, 60);
        play(reds, 50, greens, 40);

        assertThat(tables())
                .containsExactly(
                        "Monday: [1 Reds 2-0-0 120:100, 2 Greens 0-1-0 40:50]", "Tuesday: [1 Blues 0-1-0 60:70]");

        assertThat(mutation(
                                admin,
                                "updateLeagueTeam(input: { teamId: %s, divisionId: %s })".formatted(reds, tuesday),
                                "")
                        .get("__typename"))
                .isEqualTo("UpdateLeagueTeamResponse");

        assertThat(tables())
                .containsExactly(
                        "Monday: [1 Greens 0-1-0 40:50]", "Tuesday: [1 Reds 2-0-0 120:100, 2 Blues 0-1-0 60:70]");
    }

    @Test
    void aTeamThatLeft_staysInItsDivisionsTable_andStandsInNoneOnceTheDivisionIsDeleted() {
        String monday = leagues.createDivision(seasonId, "Monday");
        String tuesday = leagues.createDivision(seasonId, "Tuesday");
        String blues = teamIn(tuesday, "Blues");
        play(teamIn(monday, "Reds"), 7, blues, 3);

        MemberTestFixtures.does(admin.tester(), "deleteLeagueTeam(teamId: %s)".formatted(blues));
        assertThat(tables()).containsExactly("Monday: [1 Reds 1-0-0 7:3]", "Tuesday: [1 Blues 0-1-0 3:7]");

        MemberTestFixtures.does(admin.tester(), "deleteDivision(divisionId: %s)".formatted(tuesday));
        assertThat(tables()).containsExactly("Monday: [1 Reds 1-0-0 7:3]", "none: [1 Blues 0-1-0 3:7]");
    }

    @Test
    void equalTeamsOfDifferentDivisions_doNotTouchEachOthersRank() {
        String monday = leagues.createDivision(seasonId, "Monday");
        String tuesday = leagues.createDivision(seasonId, "Tuesday");
        String reds = teamIn(monday, "Reds");
        String blues = teamIn(monday, "Blues");
        String greens = teamIn(tuesday, "Greens");
        String whites = teamIn(tuesday, "Whites");
        play(reds, 9, blues, 1);
        play(greens, 9, whites, 1);

        assertThat(tables())
                .containsExactly(
                        "Monday: [1 Reds 1-0-0 9:1, 2 Blues 0-1-0 1:9]",
                        "Tuesday: [1 Greens 1-0-0 9:1, 2 Whites 0-1-0 1:9]");
    }

    @Test
    void soccer_goesByPoints_andSaysWhyOneOfTwoEqualTeamsStandsAbove() {
        aSeasonOf("soccer: { format: ELEVEN_ON_ELEVEN, periods: 2 }");
        String reds = leagues.createTeam(seasonId, "Reds");
        String blues = leagues.createTeam(seasonId, "Blues");
        String greens = leagues.createTeam(seasonId, "Greens");
        play(reds, 1, blues, 0);
        play(blues, 4, greens, 0);

        assertThat(pointsAndReasons()).containsExactly("Reds 3 HEAD_TO_HEAD", "Blues 3 null", "Greens 0 null");
    }

    @Test
    void volleyball_countsSets_andHasNoPoints() {
        aSeasonOf("volleyball: { format: INDOOR, bestOf: 3 }");
        play(leagues.createTeam(seasonId, "Reds"), 2, leagues.createTeam(seasonId, "Blues"), 1);

        assertThat(tables()).containsExactly("none: [1 Reds 1-0-0 2:1, 2 Blues 0-1-0 1:2]");
        assertThat(pointsAndReasons()).containsExactly("Reds null null", "Blues null null");
    }

    @Test
    void theTables_takeAsManyStatements_howeverManyDivisionsAndGames() {
        String reds = leagues.createTeam(seasonId, "Reds");
        String blues = leagues.createTeam(seasonId, "Blues");
        play(reds, 2, blues, 1);

        StatementCounter.Statements one =
                StatementCounter.preparedStatements(() -> assertThat(tables()).hasSize(1));

        String monday = leagues.createDivision(seasonId, "Monday");
        String tuesday = leagues.createDivision(seasonId, "Tuesday");
        putInDivision(jdbcTemplate, reds, monday);
        putInDivision(jdbcTemplate, blues, tuesday);
        play(reds, 3, teamIn(monday, "Greens"), 1);
        play(blues, 3, leagues.createTeam(seasonId, "Whites"), 1);

        StatementCounter.Statements three =
                StatementCounter.preparedStatements(() -> assertThat(tables()).hasSize(3));

        assertThat(three.count()).as("%s\n%s", one, three).isEqualTo(one.count());
        assertThat(three.statements())
                .filteredOn(statement -> statement.sql().contains("gr.confirmed_at is not null"))
                .hasSize(1);
    }

    private void aSeasonOf(String sport) {
        leagueId = leagues.createLeague(null, "Tables League", "PUBLIC", sport);
        seasonId = leagues.createSeason(leagueId);
    }

    private String teamIn(String divisionId, String name) {
        String teamId = leagues.createTeam(seasonId, name);
        putInDivision(jdbcTemplate, teamId, divisionId);
        return teamId;
    }

    private void play(String homeTeamId, int home, String awayTeamId, int away) {
        String gameId = leagues.scheduleGameThatHasBegun(seasonId, homeTeamId, awayTeamId, "PUBLIC");
        MemberTestFixtures.does(
                admin.tester(),
                LeagueTestFixtures.report(gameId, sideOf(gameId, homeTeamId), home, sideOf(gameId, awayTeamId), away));
    }

    private Long sideOf(String gameId, String teamId) {
        return jdbcTemplate.queryForObject(
                "select id from game_side where game_id = ? and league_team_id = ?",
                Long.class,
                Long.valueOf(gameId),
                Long.valueOf(teamId));
    }

    private List<String> tables() {
        return season("""
                tables {
                  division { name }
                  rows { rank team { name } wins losses ties scoreFor scoreAgainst }
                }
                """, "tables").stream()
                .map(table -> (table.get("division") == null ? "none" : nameOf(table.get("division"))) + ": "
                        + ((List<?>) table.get("rows"))
                                .stream().map(row -> told((Map<?, ?>) row)).toList())
                .toList();
    }

    private static String told(Map<?, ?> row) {
        return "%s %s %s-%s-%s %s:%s"
                .formatted(
                        row.get("rank"),
                        nameOf(row.get("team")),
                        row.get("wins"),
                        row.get("losses"),
                        row.get("ties"),
                        row.get("scoreFor"),
                        row.get("scoreAgainst"));
    }

    private static Object nameOf(Object named) {
        return ((Map<?, ?>) named).get("name");
    }

    private List<String> pointsAndReasons() {
        return season("tables { rows { team { name } points aheadBy } }", "tables[0].rows").stream()
                .map(row -> nameOf(row.get("team")) + " " + row.get("points") + " " + row.get("aheadBy"))
                .toList();
    }

    private List<Map<String, Object>> season(String selection, String path) {
        return graphQlTester
                .document("{ league(idOrSlug: %s) { season(id: %s) { %s } } }".formatted(leagueId, seasonId, selection))
                .execute()
                .path("league.season." + path)
                .entityList(MAP)
                .get();
    }
}
