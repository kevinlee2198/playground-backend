package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SoccerIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String SETTINGS =
            "{ __typename ... on SoccerGameMetadata { format periods minutesPerPeriod } }";
    private static final String GAME = """
            query { game(id: %s) {
              sportType
              gameStatus
              metadata %s
              participants(first: 10) { edges { node { score { __typename ... on PointsScore { points } } } } }
            } }
            """;

    private Account owner;

    @BeforeEach
    void provisionTheOwner() {
        owner = account("soccer-owner");
    }

    @ParameterizedTest
    @ValueSource(strings = {"FIVE_ON_FIVE", "SEVEN_ON_SEVEN", "ELEVEN_ON_ELEVEN"})
    void eachFormat_isCreatedAndRead(String format) {
        String gameId = createGame("format: %s, periods: 2, minutesPerPeriod: 45".formatted(format));

        assertThat(read(gameId))
                .containsEntry("sportType", "SOCCER")
                .containsEntry("metadata", settings(format, 2, 45));
    }

    @Test
    void rulesNobodyChose_areEmpty() {
        assertThat(settingsOf(createGame("format: FIVE_ON_FIVE"))).isEqualTo(settings("FIVE_ON_FIVE", null, null));
    }

    @Test
    void eachRule_canBeChangedAndClearedByItself() {
        String gameId = createGame("format: SEVEN_ON_SEVEN, periods: 2, minutesPerPeriod: 25");

        update(gameId, "periods: 4");
        assertThat(settingsOf(gameId)).isEqualTo(settings("SEVEN_ON_SEVEN", 4, 25));

        update(gameId, "minutesPerPeriod: 12");
        assertThat(settingsOf(gameId)).isEqualTo(settings("SEVEN_ON_SEVEN", 4, 12));

        update(gameId, "periods: null");
        assertThat(settingsOf(gameId)).isEqualTo(settings("SEVEN_ON_SEVEN", null, 12));

        update(gameId, "minutesPerPeriod: null");
        assertThat(settingsOf(gameId)).isEqualTo(settings("SEVEN_ON_SEVEN", null, null));
    }

    @Test
    void theSettingsOfAnotherSport_areRefused() {
        String gameId = createGame("format: FIVE_ON_FIVE, periods: 2, minutesPerPeriod: 20");

        assertRefused(
                owner, "updateGame(input: { id: %s, metadata: { basketball: { periods: 4 } } })".formatted(gameId));

        assertThat(settingsOf(gameId)).isEqualTo(settings("FIVE_ON_FIVE", 2, 20));
    }

    @Test
    void aFinishedDraw_isLoggedAndRead() {
        String gameId = loggedGameId(logGameRaw(
                owner,
                input(
                        "{ soccer: { format: ELEVEN_ON_ELEVEN, periods: 2, minutesPerPeriod: 45 } }",
                        yesterdayInChicago(),
                        side(owner, named("Reds", me()), "{ points: 1 }"),
                        side(owner, named("Blues", guest("Ann")), "{ points: 1 }"),
                        "")));

        Map<String, Object> game = read(gameId);

        assertThat(game)
                .containsEntry("gameStatus", "COMPLETE")
                .containsEntry("metadata", settings("ELEVEN_ON_ELEVEN", 2, 45));
        assertThat(scoresIn(game)).containsExactly(goals(1), goals(1));
    }

    @Test
    void aGoallessDraw_isKept_andAScoreNobodyEnteredIsMissing() {
        Sides sides = plannedTeams(owner, "soccer", "{ format: FIVE_ON_FIVE }", "PUBLIC");
        assertThat(scoresIn(read(sides.gameId()))).containsExactly(null, null);

        assertThat(mutationTypename(owner, saveGameScore(sides, "{ points: 0 }", "{ points: 0 }")))
                .isEqualTo("SaveGameScoreResponse");

        assertThat(scoresIn(read(sides.gameId()))).containsExactly(goals(0), goals(0));
    }

    @Test
    void theDefaultsOfALeague_areRead() {
        LeagueTestFixtures fixtures = new LeagueTestFixtures(owner.tester());
        String leagueId = fixtures.createLeague(
                fixtures.createOrganization("Soccer Org"),
                "Soccer League",
                "PUBLIC",
                "soccer: { format: ELEVEN_ON_ELEVEN, periods: 2, minutesPerPeriod: 45 }");

        Map<String, Object> league = field(
                body(
                        owner,
                        "query { league(idOrSlug: \"%s\") { sportType gameDefaults %s } }"
                                .formatted(leagueId, SETTINGS)),
                "league");

        assertThat(league)
                .containsEntry("sportType", "SOCCER")
                .containsEntry("gameDefaults", settings("ELEVEN_ON_ELEVEN", 2, 45));
    }

    @Test
    void theDefaultsOfASeries_areRead_andGivenToItsGames() {
        GroupTestFixtures fixtures = new GroupTestFixtures(owner.tester());
        String groupId = fixtures.createGroup("Soccer Group");
        String seriesId = fixtures.createSeries(
                groupId, "Weekly Soccer", "soccer: { format: SEVEN_ON_SEVEN, periods: 2, minutesPerPeriod: 25 }");

        Map<String, Object> group = field(
                body(
                        owner,
                        "query { group(idOrSlug: \"%s\") { series(id: %s) { sportType gameDefaults %s } } }"
                                .formatted(groupId, seriesId, SETTINGS)),
                "group");

        assertThat(map(group.get("series")))
                .containsEntry("sportType", "SOCCER")
                .containsEntry("gameDefaults", settings("SEVEN_ON_SEVEN", 2, 25));
        assertThat(settingsOf(gameFromSeries(owner, seriesId))).isEqualTo(settings("SEVEN_ON_SEVEN", 2, 25));
    }

    private String createGame(String settings) {
        Map<String, Object> created = mutation(
                owner,
                "createGame(input: { sport: { soccer: { %s } }, requestId: \"%s\", localStart: \"2026-04-01T18:00\", timeZone: \"UTC\" })"
                        .formatted(settings, UUID.randomUUID()),
                "... on CreateGameResponse { game { id } }");
        return (String) map(created.get("game")).get("id");
    }

    private void update(String gameId, String settings) {
        assertThat(mutationTypename(
                        owner,
                        "updateGame(input: { id: %s, metadata: { soccer: { %s } } })".formatted(gameId, settings)))
                .isEqualTo("UpdateGameResponse");
    }

    private Map<String, Object> read(String gameId) {
        return field(body(owner, GAME.formatted(gameId, SETTINGS)), "game");
    }

    private Object settingsOf(String gameId) {
        return read(gameId).get("metadata");
    }

    private static List<Object> scoresIn(Map<String, Object> game) {
        return ((List<?>) map(game.get("participants")).get("edges"))
                .stream().map(edge -> map(map(edge).get("node")).get("score")).toList();
    }

    private static Map<String, Object> goals(int goals) {
        return Map.of("__typename", "PointsScore", "points", goals);
    }

    private static Map<String, Object> settings(String format, Integer periods, Integer minutesPerPeriod) {
        Map<String, Object> settings = new HashMap<>();
        settings.put("__typename", "SoccerGameMetadata");
        settings.put("format", format);
        settings.put("periods", periods);
        settings.put("minutesPerPeriod", minutesPerPeriod);
        return settings;
    }
}
