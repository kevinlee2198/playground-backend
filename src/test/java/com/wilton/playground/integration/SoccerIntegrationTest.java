package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class SoccerIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String SETTINGS =
            "{ __typename ... on SoccerGameMetadata { format periods minutesPerPeriod } }";

    private Account owner;

    @BeforeEach
    void provisionTheOwner() {
        owner = account("soccer-owner");
    }

    @Test
    void everySetting_isCreatedAndRead() {
        String gameId = createGame("format: ELEVEN_ON_ELEVEN, periods: 2, minutesPerPeriod: 45");

        assertThat(read(gameId))
                .containsEntry("sportType", "SOCCER")
                .containsEntry("metadata", settings("ELEVEN_ON_ELEVEN", 2, 45));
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
        return field(
                body(owner, "query { game(id: %s) { sportType metadata %s } }".formatted(gameId, SETTINGS)), "game");
    }

    private Object settingsOf(String gameId) {
        return read(gameId).get("metadata");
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
