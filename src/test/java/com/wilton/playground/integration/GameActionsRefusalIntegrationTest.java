package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

class GameActionsRefusalIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private Account owner;

    @BeforeEach
    void provisionTheOwner() {
        owner = account("game-refusal-owner");
    }

    @ParameterizedTest
    @MethodSource("callsOfAScreen")
    @ValueSource(strings = "cancelGame(input: { gameId: %s })")
    void aGameThatDoesNotExist_isRefused(String call) {
        assertRefused(owner, call.formatted(999_999_999));
    }

    @ParameterizedTest
    @MethodSource("callsOfAScreen")
    void aHiddenGame_isRefused_andNothingIsSaved(String call) {
        String gameId = createPublicBasketballGameAndGetId(owner.tester());
        change("updateGame(input: { id: %s, visibility: PRIVATE })", gameId, "UpdateGameResponse");
        Map<String, Object> before = savedGame(gameId);

        assertRefused(account("game-refusal-stranger"), call.formatted(gameId));

        assertThat(savedGame(gameId)).isEqualTo(before);
    }

    @Test
    void anUpdateWithTheStartAfterTheEnd_isInput_andNothingIsSaved() {
        String gameId = createPublicBasketballGameAndGetId(owner.tester());
        change("startGame(input: { id: %s })", gameId, "StartGameResponse");
        change("endGame(input: { id: %s })", gameId, "EndGameResponse");
        Map<String, Object> before = savedGame(gameId);

        String call = "updateGame(input: { id: %s, startDate: \"%s\", description: \"Later\", visibility: PRIVATE })"
                .formatted(gameId, Instant.now().plus(Duration.ofDays(1)));

        assertThat(mutationTypename(owner, call)).isEqualTo("InputError");
        assertThat(savedGame(gameId)).isEqualTo(before);
    }

    @Test
    void anUpdateOfAFixedSetting_isRefused_andNothingIsSaved() {
        String gameId = logTennisSingles(owner, me(), guest("Dave"), false);
        Map<String, Object> before = savedGame(gameId);

        assertRefused(
                owner,
                "updateGame(input: { id: %s, description: \"Later\", visibility: PUBLIC, statEntryMode: OPEN })"
                        .formatted(gameId));

        assertThat(savedGame(gameId)).isEqualTo(before);
    }

    @Test
    void theSettingsOfAnotherSport_areRefused_andNothingIsSaved() {
        String gameId = createPublicBasketballGameAndGetId(owner.tester());
        Map<String, Object> before = savedGame(gameId);

        assertRefused(
                owner,
                "updateGame(input: { id: %s, startDate: \"%s\", metadata: { tennis: { bestOf: 3 } } })"
                        .formatted(gameId, Instant.now()));

        assertThat(savedGame(gameId)).isEqualTo(before);
    }

    private static Stream<String> callsOfAScreen() {
        return Stream.of(
                "updateGame(input: { id: %s, description: \"Later\" })",
                "deleteGame(input: { id: %s })",
                "startGame(input: { id: %s })",
                "finalizeGameResults(input: { id: %s })",
                "unfinalizeGameResults(input: { id: %s })");
    }

    private void change(String call, String gameId, String success) {
        assertThat(mutationTypename(owner, call.formatted(gameId))).isEqualTo(success);
    }

    private Map<String, Object> savedGame(String gameId) {
        return jdbcTemplate.queryForMap("SELECT * FROM game WHERE id = ?", Long.parseLong(gameId));
    }

    private static void assertRefused(Account caller, String call) {
        assertThat(mutationTypename(caller, call)).isEqualTo("RefusedError");
    }
}
