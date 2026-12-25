package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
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
    @MethodSource({"callsOfAScreen", "callsAboutAPerson", "callsAboutAnInvitation"})
    @ValueSource(strings = "cancelGame(input: { gameId: %s })")
    void aGameThatDoesNotExist_isRefused(String call) {
        assertRefused(owner, call.formatted(999_999_999, owner.id()));
    }

    @ParameterizedTest
    @MethodSource("callsAboutAPerson")
    void aPersonInAHiddenGame_isRefused_andNothingIsSaved(String call) {
        String gameId = createPublicBasketballGameAndGetId(owner.tester());
        change("updateGame(input: { id: %s, visibility: PRIVATE })", gameId, "UpdateGameResponse");
        Account editor = account("game-refusal-editor");
        change("addGameEditor(input: { gameId: %s, userId: " + editor.id() + " })", gameId, "AddGameEditorResponse");
        List<Map<String, Object>> before = savedPeople(gameId);
        Account stranger = account("game-refusal-stranger");
        Account newcomer = account("game-refusal-newcomer");

        assertRefused(stranger, call.formatted(gameId, newcomer.id()));
        assertRefused(stranger, call.formatted(gameId, editor.id()));

        assertThat(savedPeople(gameId)).isEqualTo(before);
    }

    @ParameterizedTest
    @MethodSource("callsAboutAnEditor")
    void aPersonWhoDoesNotExist_isRefused_andTheOwnerStaysTheOwner(String call) {
        String gameId = createPublicBasketballGameAndGetId(owner.tester());
        List<Map<String, Object>> before = savedPeople(gameId);

        assertRefused(owner, call.formatted(gameId, 999_999_999));

        assertThat(savedPeople(gameId)).isEqualTo(before);
    }

    @ParameterizedTest
    @MethodSource("callsThatMakeAMember")
    void aBlockInEitherDirection_isAnsweredLikeAPersonWhoDoesNotExist(String call) {
        String gameId = createPublicBasketballGameAndGetId(owner.tester());
        Account blockedByOwner = account("game-refusal-blocked");
        Account blockerOfOwner = account("game-refusal-blocker");
        block(owner, blockedByOwner);
        block(blockerOfOwner, owner);
        List<Map<String, Object>> before = savedPeople(gameId);
        long revision = gameRevision(owner.tester(), gameId);

        Map<String, Object> missing = refusalOf(call.formatted(gameId, 999_999_999));

        assertThat(missing).containsEntry("__typename", "RefusedError");
        assertThat(refusalOf(call.formatted(gameId, blockedByOwner.id()))).isEqualTo(missing);
        assertThat(refusalOf(call.formatted(gameId, blockerOfOwner.id()))).isEqualTo(missing);
        assertThat(savedPeople(gameId)).isEqualTo(before);
        assertThat(gameRevision(owner.tester(), gameId)).isEqualTo(revision);
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM notification", Long.class))
                .isZero();
    }

    @ParameterizedTest
    @MethodSource("callsThatMakeAMember")
    void aBlockAfterSomeoneBecameAnEditor_changesNothingForThem(String call) {
        String gameId = createPublicBasketballGameAndGetId(owner.tester());
        Account editor = account("game-refusal-editor");
        change("addGameEditor(input: { gameId: %s, userId: " + editor.id() + " })", gameId, "AddGameEditorResponse");
        block(editor, owner);

        assertThat(mutationTypename(owner, call.formatted(gameId, editor.id())))
                .isIn("AddGameEditorResponse", "TransferGameOwnershipResponse");
    }

    @ParameterizedTest
    @MethodSource("callsAboutAnInvitation")
    void anInvitationOfOtherPeople_isRefused_andStaysOpen(String call) {
        String gameId = createPublicBasketballGameAndGetId(owner.tester());
        Account invitee = account("game-refusal-invitee");
        change(
                "sendGameInvitation(input: { gameId: %s, userId: " + invitee.id() + " })",
                gameId,
                "SendGameInvitationResponse");
        List<Map<String, Object>> before = savedPeople(gameId);
        Long invitationId = jdbcTemplate.queryForObject("SELECT id FROM game_invitation", Long.class);

        assertRefused(account("game-refusal-stranger"), call.formatted(invitationId));

        assertThat(savedPeople(gameId)).isEqualTo(before);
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

    private static Stream<String> callsAboutAPerson() {
        return Stream.concat(
                Stream.of(
                        "sendGameInvitation(input: { gameId: %s, userId: %d })",
                        "sendGameInvitations(input: { gameId: %s, userIds: [%d] })"),
                callsAboutAnEditor());
    }

    private static Stream<String> callsAboutAnEditor() {
        return Stream.concat(Stream.of("removeGameEditor(input: { gameId: %s, userId: %d })"), callsThatMakeAMember());
    }

    private static Stream<String> callsThatMakeAMember() {
        return Stream.of(
                "addGameEditor(input: { gameId: %s, userId: %d })",
                "transferGameOwnership(input: { gameId: %s, userId: %d })");
    }

    private static Stream<String> callsAboutAnInvitation() {
        return Stream.of(
                "acceptGameInvitation(input: { invitationId: %s })",
                "declineGameInvitation(input: { invitationId: %s })",
                "cancelGameInvitation(input: { invitationId: %s })");
    }

    private List<Map<String, Object>> savedPeople(String gameId) {
        return jdbcTemplate.queryForList("""
                SELECT user_id, role FROM game_member WHERE game_id = ?
                UNION ALL SELECT invitee_id, status FROM game_invitation WHERE game_id = ?
                ORDER BY 1, 2
                """, Long.parseLong(gameId), Long.parseLong(gameId));
    }

    private void change(String call, String gameId, String success) {
        assertThat(mutationTypename(owner, call.formatted(gameId))).isEqualTo(success);
    }

    private Map<String, Object> savedGame(String gameId) {
        return jdbcTemplate.queryForMap("SELECT * FROM game WHERE id = ?", Long.parseLong(gameId));
    }

    private Map<String, Object> refusalOf(String call) {
        Map<String, Object> answer = new HashMap<>(mutation(owner, call, "... on RefusedError { message reference }"));
        assertThat(answer.remove("reference")).isNotNull();
        return answer;
    }

    private static void assertRefused(Account caller, String call) {
        assertThat(mutationTypename(caller, call)).isEqualTo("RefusedError");
    }
}
