package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;

class RecordedGameGuardsIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String NOT_ADDABLE = "PlayerNotAddableError";
    private static final String BASKETBALL = "{ basketball: { format: FIVE_ON_FIVE } }";
    private static final String YOUTUBE_URL = "https://www.youtube.com/watch?v=dQw4w9WgXcQ";

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Account owner;
    private Account other;

    @BeforeEach
    void provisionAccounts() {
        owner = account("rgg-owner");
        other = account("rgg-other");
    }

    @Test
    void owner_addUserToTeamInstance_otherAccount_playerNotAddable() {
        Map<String, String> teams = teams(loggerOnTeam1());

        assertNotAddable(owner, addUserCall(teams.get("Rivals"), other), "addUserToTeamInstance", other);
        assertThat(roster(teams.get("Rivals"))).isEmpty();
    }

    @Test
    void owner_addGameParticipant_otherAccount_playerNotAddable() {
        String gameId = logTennisSingles(owner, me(), guest("Dave"), false);

        assertNotAddable(
                owner,
                "addGameParticipant(input: { individual: { gameId: %s, userId: %s } })".formatted(gameId, other.id()),
                "addGameParticipant",
                other);
        assertThat(individualRowCount(gameId)).isEqualTo(2);
    }

    @Test
    void owner_updateGameParticipant_rosterWithAnotherAccount_playerNotAddable() {
        Map<String, String> teams = teams(loggerOnTeam1());

        assertNotAddable(
                owner,
                "updateGameParticipant(input: { teamInstance: { id: %s, userIds: [%s, %s] } })"
                        .formatted(teams.get("Hoopers"), owner.id(), other.id()),
                "updateGameParticipant",
                other);
        assertThat(roster(teams.get("Hoopers"))).containsExactly(owner.id());
    }

    @Test
    void owner_createTeamWithAnotherAccount_playerNotAddable() {
        String gameId = loggerOnTeam1();

        assertNotAddable(
                owner,
                "addGameParticipant(input: { teamInstance: { gameId: %s, name: \"Third\", userIds: [%s] } })"
                        .formatted(gameId, other.id()),
                "addGameParticipant",
                other);
        assertThat(teams(gameId)).containsOnlyKeys("Hoopers", "Rivals");
    }

    @Test
    void ownerOnTeam1_addsThemselvesToTeam2_playerNotAddable() {
        Map<String, String> teams = teams(loggerOnTeam1());

        assertNotAddable(owner, addUserCall(teams.get("Rivals"), owner), "addUserToTeamInstance", owner);
        assertThat(roster(teams.get("Rivals"))).isEmpty();
    }

    @Test
    void ownerNotOnASide_guestsOnlyBasketball_addsThemselvesToTeam2_succeeds() {
        Map<String, String> teams = teams(guestsOnlyBasketball());

        assertThat(mutationTypename(owner, addUserCall(teams.get("Rivals"), owner)))
                .isEqualTo("AddUserToTeamInstanceResponse");
        assertThat(roster(teams.get("Rivals"))).containsExactly(owner.id());
    }

    @Test
    void owner_addsThemselvesAsAThirdSinglesSide_playerNotAddable() {
        String gameId = logTennisSingles(owner, guest("Ann"), guest("Bo"), false);

        assertNotAddable(
                owner,
                "addGameParticipant(input: { individual: { gameId: %s, userId: %s } })".formatted(gameId, owner.id()),
                "addGameParticipant",
                owner);
        assertThat(individualRowCount(gameId)).isEqualTo(2);
    }

    @Test
    void editor_addsThemselvesToALoggedGameAlreadyOnASide_playerNotAddable() {
        String gameId = guestsOnlyBasketball();
        Map<String, String> teams = teams(gameId);
        Account editor = editor(gameId);
        assertThat(mutationTypename(editor, addUserCall(teams.get("Hoopers"), editor)))
                .isEqualTo("AddUserToTeamInstanceResponse");

        assertNotAddable(editor, addUserCall(teams.get("Rivals"), editor), "addUserToTeamInstance", editor);
        assertThat(roster(teams.get("Rivals"))).isEmpty();
    }

    @Test
    void owner_addGuestToTeamInstance_succeeds_guestIsOrganizer() {
        Map<String, String> teams = teams(loggerOnTeam1());

        assertThat(mutationTypename(
                        owner,
                        "addGuestToTeamInstance(input: { teamInstanceId: %s, displayName: \"Cy\" })"
                                .formatted(teams.get("Rivals"))))
                .isEqualTo("AddGuestToTeamInstanceResponse");
        assertThat(jdbcTemplate.queryForList(
                        "SELECT source FROM guest_participant WHERE display_name = 'Cy'", String.class))
                .containsExactly("ORGANIZER");
    }

    @Test
    void stranger_selfJoin_isForbidden() {
        Account stranger = account("rgg-stranger");
        Map<String, String> teams = teams(loggerOnTeam1());
        String singlesId = logTennisSingles(owner, me(), guest("Dave"), false);

        assertForbidden(stranger, addUserCall(teams.get("Rivals"), stranger));
        assertForbidden(
                stranger,
                "addGameParticipant(input: { individual: { gameId: %s, userId: %s } })"
                        .formatted(singlesId, stranger.id()));
        assertThat(roster(teams.get("Rivals"))).isEmpty();
        assertThat(individualRowCount(singlesId)).isEqualTo(2);
    }

    @Test
    void stranger_selfJoin_onAPublicLoggedGame_isForbidden() {
        Account stranger = account("rgg-public-stranger");
        String basketballId = loggedPublic(owner, BASKETBALL, named("Hoopers", me()), named("Rivals", guest("Ann")));
        Map<String, String> teams = teams(basketballId);
        String singlesId = loggedPublic(owner, TENNIS_SINGLES, me(), guest("Dave"));

        assertForbidden(stranger, addUserCall(teams.get("Rivals"), stranger));
        assertForbidden(stranger, selfJoinSinglesCall(singlesId, stranger));
        assertThat(roster(teams.get("Rivals"))).isEmpty();
        assertThat(individualRowCount(singlesId)).isEqualTo(2);
    }

    @Test
    void stranger_withToken_cannotJoin_cannotAddMedia_cannotSaveStats() {
        Account stranger = account("rgg-token-stranger");
        String gameId = loggedPublic(owner, TENNIS_SINGLES, me(), guest("Dave"));
        assertThat(readsWithToken(stranger, gameId, tokenOf(owner, gameId))).isTrue();

        assertForbidden(stranger, selfJoinSinglesCall(gameId, stranger));
        assertThat(mutationTypename(
                        stranger,
                        "addGameMediaLink(input: { gameId: %s, url: \"%s\" })".formatted(gameId, YOUTUBE_URL)))
                .isEqualTo("GameNotFoundError");
        assertThat(mutationTypename(
                        stranger,
                        "saveTennisStats(input: { userId: %s, gameId: %s, aces: 3 })".formatted(stranger.id(), gameId)))
                .isEqualTo("GameNotFoundError");
        assertThat(individualRowCount(gameId)).isEqualTo(2);
        assertThat(countFor("game_media", gameId)).isZero();
        assertThat(countFor("tennis_stats", gameId)).isZero();
    }

    @Test
    void viewerCanJoin_isFalse_forAnOwnerAndAnEditorNotOnASide() {
        String singlesId = logTennisSingles(owner, guest("Ann"), guest("Bo"), false);
        String basketballId = guestsOnlyBasketball();
        Account editor = editor(singlesId);
        addEditor(basketballId, editor);

        for (String gameId : List.of(singlesId, basketballId)) {
            for (Account viewer : List.of(owner, editor)) {
                viewer.tester()
                        .document("query { game(id: %s) { viewerCan { join } } }".formatted(gameId))
                        .execute()
                        .path("game.viewerCan.join")
                        .entity(Boolean.class)
                        .isEqualTo(false);
            }
        }
    }

    @Test
    void finalizeGameResults_onALoggedGame_invalidGameStatusTransitionError() {
        String gameId = logTennisSingles(owner, me(), guest("Dave"), true);

        Map<String, Object> result = mutation(
                owner,
                "finalizeGameResults(input: { id: %s })".formatted(gameId),
                "... on InvalidGameStatusTransitionError { currentStatus }");

        assertThat(result)
                .containsEntry("__typename", "InvalidGameStatusTransitionError")
                .containsEntry("currentStatus", "COMPLETE");
        Map<String, Object> game = owner.tester()
                .document("query { game(id: %s) { gameStatus viewerCan { finalizeResults } } }".formatted(gameId))
                .execute()
                .path("game")
                .entity(MAP)
                .get();
        assertThat(game).containsEntry("gameStatus", "COMPLETE");
        assertThat(map(game.get("viewerCan"))).containsEntry("finalizeResults", false);
    }

    @Test
    void startEndCancelUnfinalize_onALoggedGame_allRefused() {
        String gameId = logTennisSingles(owner, me(), guest("Dave"), true);

        for (String call : List.of(
                "startGame(input: { id: %s })",
                "endGame(input: { id: %s })",
                "cancelGame(input: { gameId: %s })",
                "unfinalizeGameResults(input: { id: %s })")) {
            assertThat(mutation(
                            owner, call.formatted(gameId), "... on InvalidGameStatusTransitionError { currentStatus }"))
                    .as(call)
                    .containsEntry("__typename", "InvalidGameStatusTransitionError")
                    .containsEntry("currentStatus", "COMPLETE");
        }
        assertThat(jdbcTemplate.queryForObject(
                        "SELECT game_status FROM game WHERE id = ?", String.class, Long.parseLong(gameId)))
                .isEqualTo("COMPLETE");
    }

    @Test
    void sendGameInvitation_onALoggedGame_gameCompleteError() {
        String gameId = logTennisSingles(owner, me(), guest("Dave"), false);

        assertThat(mutation(
                        owner,
                        "sendGameInvitation(input: { gameId: %s, userId: %s })".formatted(gameId, other.id()),
                        ""))
                .containsEntry("__typename", "GameCompleteError");
        assertThat(jdbcTemplate.queryForObject(
                        "SELECT count(*) FROM game_invitation WHERE game_id = ?", Long.class, Long.parseLong(gameId)))
                .isZero();
    }

    @Test
    void sendGameInvitations_onALoggedGame_gameCompleteError() {
        String gameId = logTennisSingles(owner, me(), guest("Dave"), false);

        assertThat(mutation(
                        owner,
                        "sendGameInvitations(input: { gameId: %s, userIds: [%s] })".formatted(gameId, other.id()),
                        ""))
                .containsEntry("__typename", "GameCompleteError");
        assertThat(jdbcTemplate.queryForObject(
                        "SELECT count(*) FROM game_invitation WHERE game_id = ?", Long.class, Long.parseLong(gameId)))
                .isZero();
    }

    @Test
    void updateGame_onALoggedGame_eachRuleReturnsItsCode() {
        String gameId = logTennisSingles(owner, me(), guest("Dave"), false);
        String before = gameRow(gameId);

        assertThat(updateGame(gameId, "startDate: \"2026-01-01T00:00:00Z\", description: \"x\""))
                .containsEntry("field", "startDate")
                .containsEntry("code", "START_NOT_EDITABLE");
        assertThat(updateGame(gameId, "statEntryMode: OPEN"))
                .containsEntry("field", "statEntryMode")
                .containsEntry("code", "STAT_ENTRY_MODE_FIXED");
        assertThat(updateGame(gameId, "visibility: PROTECTED"))
                .containsEntry("field", "visibility")
                .containsEntry("code", "VISIBILITY_NOT_ALLOWED");
        assertThat(updateGame(gameId, "description: \"%s\"".formatted("d".repeat(1001))))
                .containsEntry("field", "description")
                .containsEntry("code", "DESCRIPTION_TOO_LONG")
                .containsEntry("message", "Use at most 1,000 characters.");
        assertThat(gameRow(gameId)).isEqualTo(before);

        assertThat(updateGame(gameId, "statEntryMode: SELF_REPORT, description: \"%s\"".formatted("d".repeat(1000))))
                .containsEntry("__typename", "UpdateGameResponse");
        assertThat(jdbcTemplate.queryForObject(
                        "SELECT length(description) FROM game WHERE id = ?", Integer.class, Long.parseLong(gameId)))
                .isEqualTo(1000);
    }

    private Map<String, Object> updateGame(String gameId, String fields) {
        return mutation(
                owner,
                "updateGame(input: { id: %s, %s })".formatted(gameId, fields),
                "... on InvalidInputError { message field code }");
    }

    private String gameRow(String gameId) {
        return jdbcTemplate.queryForObject(
                "SELECT concat_ws('|', start_date, stat_entry_mode, visibility, description) FROM game WHERE id = ?",
                String.class,
                Long.parseLong(gameId));
    }

    private String loggerOnTeam1() {
        return logBasketball(owner, named("Hoopers", me()), named("Rivals", guest("Ann")), false);
    }

    private String guestsOnlyBasketball() {
        return logBasketball(owner, named("Hoopers", guest("Ann")), named("Rivals", guest("Bo")), false);
    }

    private Map<String, String> teams(String gameId) {
        List<Map<String, Object>> nodes = owner.tester()
                .document("""
                        query {
                          game(id: %s) {
                            participants(first: 10) { edges { node { ... on TeamInstance { id name } } } }
                          }
                        }
                        """.formatted(gameId))
                .execute()
                .path("game.participants.edges[*].node")
                .entityList(MAP)
                .get();
        Map<String, String> idsByName = new HashMap<>();
        for (Map<String, Object> node : nodes) {
            idsByName.put((String) node.get("name"), (String) node.get("id"));
        }
        return idsByName;
    }

    private Account editor(String gameId) {
        Account editor = account("rgg-editor");
        addEditor(gameId, editor);
        return editor;
    }

    private void addEditor(String gameId, Account editor) {
        assertThat(mutationTypename(
                        owner, "addGameEditor(input: { gameId: %s, userId: %s })".formatted(gameId, editor.id())))
                .isEqualTo("AddGameEditorResponse");
    }

    private List<Long> roster(String teamId) {
        return jdbcTemplate.queryForList(
                "SELECT user_id FROM team_instance_members WHERE team_instance_id = ? ORDER BY user_id",
                Long.class,
                Long.parseLong(teamId));
    }

    private long individualRowCount(String gameId) {
        return countFor("individual_participant", gameId);
    }

    private long countFor(String table, String gameId) {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM " + table + " WHERE game_id = ?", Long.class, Long.parseLong(gameId));
    }

    private static boolean readsWithToken(Account reader, String gameId, String token) {
        Map<String, Object> response = reader.tester()
                .document("query($id: ID!, $token: String) { game(id: $id, token: $token) { id } }")
                .variable("id", gameId)
                .variable("token", token)
                .execute()
                .returnResponse()
                .toMap();
        return response.get("errors") == null
                && map(response.get("data")).get("game") instanceof Map<?, ?> game
                && gameId.equals(game.get("id"));
    }

    private static String addUserCall(String teamId, Account account) {
        return "addUserToTeamInstance(input: { teamInstanceId: %s, userId: %s })".formatted(teamId, account.id());
    }

    private static String selfJoinSinglesCall(String gameId, Account account) {
        return "addGameParticipant(input: { individual: { gameId: %s, userId: %s } })".formatted(gameId, account.id());
    }

    private static void assertNotAddable(Account caller, String call, String field, Account... refused) {
        List<String> expected = Arrays.stream(refused)
                .map(Account::id)
                .sorted()
                .map(String::valueOf)
                .toList();
        GraphQlTester.Response response = caller.tester()
                .document("mutation { " + call + " { __typename ... on PlayerNotAddableError { message userIds } } }")
                .execute();
        response.path(field + ".__typename").entity(String.class).isEqualTo(NOT_ADDABLE);
        response.path(field + ".message").entity(String.class).isEqualTo("These accounts can't be added to this game.");
        assertThat(response.path(field + ".userIds").entityList(String.class).get())
                .isEqualTo(expected);
    }

    private static void assertForbidden(Account caller, String call) {
        GraphQlTester.Response response = caller.tester()
                .document("mutation { " + call + " { __typename } }")
                .execute();
        response.errors()
                .satisfy(errors -> assertThat(errors)
                        .extracting(error -> error.getExtensions().get("classification"))
                        .containsExactly("FORBIDDEN"));
        response.path("$.data").valueIsNull();
    }
}
