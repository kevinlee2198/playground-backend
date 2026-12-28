package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;

class EndGameRefusalIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private HttpGraphQlTester owner;

    @BeforeEach
    void provisionTheOwner() {
        owner = authenticatedTester("end-refusal-owner");
        provisionUser(owner);
    }

    @Test
    void aGameThatDoesNotExist_isRefused() {
        assertRefused(owner, "id: 999999999");
    }

    @Test
    void someoneWhoMayNotSeeTheGame_isRefused() {
        String gameId = gameInProgress();
        change("updateGame", "id: %s, visibility: PRIVATE".formatted(gameId), "UpdateGameResponse");
        HttpGraphQlTester other = authenticatedTester("end-refusal-other");
        provisionUser(other);

        assertRefused(other, "id: " + gameId);

        assertThat(savedGame(gameId)).containsEntry("game_status", "IN_PROGRESS");
    }

    @Test
    void aCancelledGame_isRefused() {
        String gameId = createPublicBasketballGameAndGetId(owner);
        change("cancelGame", "gameId: " + gameId, "CancelGameResponse");

        assertRefused(owner, "id: " + gameId);

        assertThat(savedGame(gameId)).containsEntry("game_status", "CANCELLED");
    }

    @Test
    void anEndBeforeTheRealStart_isRefused_andNothingIsSaved_evenAfterThePlannedStart() {
        String gameId = createPublicBasketballGameAndGetId(owner);
        change("startGame", "id: %s, startedAt: \"2026-04-01T18:20:00Z\"".formatted(gameId), "StartGameResponse");
        long revision = gameRevision(owner, gameId);

        assertRefused(owner, "id: %s, endedAt: \"2026-04-01T18:10:00Z\"".formatted(gameId));

        assertThat(savedGame(gameId))
                .containsEntry("game_status", "IN_PROGRESS")
                .containsEntry("ended_at", null);
        assertThat(gameRevision(owner, gameId)).isEqualTo(revision);
    }

    private String gameInProgress() {
        String gameId = createPublicBasketballGameAndGetId(owner);
        change("startGame", "id: " + gameId, "StartGameResponse");
        return gameId;
    }

    private void change(String mutation, String input, String success) {
        owner.document("mutation { %s(input: { %s }) { __typename } }".formatted(mutation, input))
                .execute()
                .path(mutation + ".__typename")
                .entity(String.class)
                .isEqualTo(success);
    }

    private Map<String, Object> savedGame(String gameId) {
        return jdbcTemplate.queryForMap("SELECT game_status, ended_at FROM game WHERE id = ?", Long.parseLong(gameId));
    }

    private static void assertRefused(HttpGraphQlTester caller, String input) {
        Map<String, String> answer = caller.document(
                        "mutation { endGame(input: { %s }) { __typename ... on RefusedError { reference } } }"
                                .formatted(input))
                .execute()
                .path("endGame")
                .entity(new ParameterizedTypeReference<Map<String, String>>() {})
                .get();

        assertThat(answer).containsEntry("__typename", "RefusedError");
        assertThat(answer.get("reference")).hasSize(36);
    }
}
