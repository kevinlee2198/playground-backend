package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.ResponseError;
import org.springframework.graphql.test.tester.GraphQlTester;

class RecordedGameRemovalIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String YOUTUBE_URL = "https://www.youtube.com/watch?v=dQw4w9WgXcQ";
    private static final String BASKETBALL_STATS = "basketball_stats";
    private static final String TENNIS_STATS = "tennis_stats";

    private Account owner;

    @BeforeEach
    void provisionOwner() {
        owner = account("rgr-owner");
    }

    @Test
    void loggerLeavesTheirTeam_statsGone_recordWritten_sideAndGuestsStay() {
        String gameId = scoredBasketball();
        Map<String, String> teams = teams(gameId);
        saveOwnStats(owner, "saveBasketballStats", gameId, "assists: 2");
        assertThat(mutationTypename(
                        owner, "addGameMediaLink(input: { gameId: %s, url: \"%s\" })".formatted(gameId, YOUTUBE_URL)))
                .isEqualTo("AddGameMediaLinkResponse");

        assertThat(mutationTypename(owner, removeUserCall(teams.get("A"), owner)))
                .isEqualTo("RemoveUserFromTeamInstanceResponse");

        assertThat(teams(gameId)).isEqualTo(teams);
        assertThat(roster(teams.get("A"))).isEmpty();
        assertThat(guestNames(teams.get("A"))).containsExactly("Cy");
        assertThat(teamScore(teams.get("A"))).isEqualTo(21);
        assertThat(statsCount(BASKETBALL_STATS, owner, gameId)).isZero();
        assertThat(selfRemovals(gameId)).containsExactly(owner.id());
        assertThat(countFor("game_tag", gameId)).isZero();
        assertThat(countFor("game_media", gameId)).isOne();
    }

    @Test
    void singlesLogger_removesThemselves_sideAndScoreStay_participantIsNull_statsGone() {
        String gameId = logTennisSingles(owner, me(), guest("Cy"), true);
        saveOwnStats(owner, "saveTennisStats", gameId, "aces: 3");
        Long rowId = singlesRowOf(gameId, owner);
        List<Map<String, Object>> setsBefore = setScores(rowId);

        Map<String, Object> removed = removeSinglesRow(rowId);

        assertThat(removed)
                .containsEntry("__typename", "RemoveGameParticipantResponse")
                .containsEntry("id", String.valueOf(rowId));
        assertThat(countFor("individual_participant", gameId)).isEqualTo(2);
        Map<String, Object> row =
                jdbcTemplate.queryForMap("SELECT user_id, vacated_at FROM individual_participant WHERE id = ?", rowId);
        assertThat(row.get("user_id")).isNull();
        assertThat(row.get("vacated_at")).isNotNull();
        assertThat(setScores(rowId)).isNotEmpty().isEqualTo(setsBefore);
        assertThat(participantTypenames(gameId)).containsExactlyInAnyOrder(null, "GuestParticipant");
        assertThat(statsCount(TENNIS_STATS, owner, gameId)).isZero();
        assertThat(selfRemovals(gameId)).containsExactly(owner.id());
    }

    @Test
    void singlesLogger_removesThemselvesInABatch_sideAndScoreStay_statsGone_recorded() {
        String gameId = logTennisSingles(owner, me(), guest("Cy"), true);
        saveOwnStats(owner, "saveTennisStats", gameId, "aces: 3");
        Long rowId = singlesRowOf(gameId, owner);
        List<Map<String, Object>> setsBefore = setScores(rowId);

        Map<String, Object> removed = mutation(
                owner,
                "removeGameParticipants(input: { individuals: { ids: [%s] } })".formatted(rowId),
                "... on RemoveGameParticipantsResponse { ids }");

        assertThat(removed)
                .containsEntry("__typename", "RemoveGameParticipantsResponse")
                .containsEntry("ids", List.of(String.valueOf(rowId)));
        assertThat(countFor("individual_participant", gameId)).isEqualTo(2);
        Map<String, Object> row =
                jdbcTemplate.queryForMap("SELECT user_id, vacated_at FROM individual_participant WHERE id = ?", rowId);
        assertThat(row.get("user_id")).isNull();
        assertThat(row.get("vacated_at")).isNotNull();
        assertThat(setScores(rowId)).isNotEmpty().isEqualTo(setsBefore);
        assertThat(statsCount(TENNIS_STATS, owner, gameId)).isZero();
        assertThat(selfRemovals(gameId)).containsExactly(owner.id());
    }

    @Test
    void owner_deletesTheFormerPlayerSide_removesItAndItsScore() {
        String gameId = logTennisSingles(owner, me(), guest("Cy"), true);
        Long rowId = singlesRowOf(gameId, owner);
        assertThat(removeSinglesRow(rowId)).containsEntry("__typename", "RemoveGameParticipantResponse");

        assertThat(removeSinglesRow(rowId))
                .containsEntry("__typename", "RemoveGameParticipantResponse")
                .containsEntry("id", String.valueOf(rowId));

        assertThat(countFor("individual_participant", gameId)).isOne();
        assertThat(jdbcTemplate.queryForObject(
                        "SELECT count(*) FROM tennis_individual_metadata WHERE individual_participant_id = ?",
                        Long.class,
                        rowId))
                .isZero();
        assertThat(setScores(rowId)).isEmpty();
        assertThat(selfRemovals(gameId)).containsExactly(owner.id());
    }

    @Test
    void editorRemovesTheOwnerFromTheTeam_ownersStatsGone_noRecord() {
        String gameId = scoredBasketball();
        Map<String, String> teams = teams(gameId);
        saveOwnStats(owner, "saveBasketballStats", gameId, "assists: 2");
        Account editor = editor(gameId);

        assertThat(mutationTypename(editor, removeUserCall(teams.get("A"), owner)))
                .isEqualTo("RemoveUserFromTeamInstanceResponse");

        assertThat(statsCount(BASKETBALL_STATS, owner, gameId)).isZero();
        assertThat(selfRemovals(gameId)).isEmpty();
    }

    @Test
    void removeUsersFromTeamInstance_ownerRemovesThemselvesAndTheEditor_bothStatsGone_onlyTheOwnerRecorded() {
        String gameId = scoredBasketball();
        Map<String, String> teams = teams(gameId);
        Account editor = editorOn(gameId, teams.get("A"));
        saveOwnStats(owner, "saveBasketballStats", gameId, "assists: 2");
        saveOwnStats(editor, "saveBasketballStats", gameId, "assists: 4");

        assertThat(mutationTypename(
                        owner,
                        "removeUsersFromTeamInstance(input: { teamInstanceId: %s, userIds: [%s, %s] })"
                                .formatted(teams.get("A"), owner.id(), editor.id())))
                .isEqualTo("RemoveUsersFromTeamInstanceResponse");

        assertThat(statsCount(BASKETBALL_STATS, owner, gameId)).isZero();
        assertThat(statsCount(BASKETBALL_STATS, editor, gameId)).isZero();
        assertThat(selfRemovals(gameId)).containsExactly(owner.id());
    }

    @Test
    void deleteTeamInstances_ownerDeletesBothTeams_everyonesStatsGone_ownerRecorded() {
        String gameId = scoredBasketball();
        Map<String, String> teams = teams(gameId);
        Account editor = editorOn(gameId, teams.get("B"));
        saveOwnStats(owner, "saveBasketballStats", gameId, "assists: 2");
        saveOwnStats(editor, "saveBasketballStats", gameId, "assists: 4");

        assertThat(mutationTypename(
                        owner,
                        "removeGameParticipants(input: { teamInstances: { ids: [%s, %s] } })"
                                .formatted(teams.get("A"), teams.get("B"))))
                .isEqualTo("RemoveGameParticipantsResponse");

        assertThat(countFor("team_instance", gameId)).isZero();
        assertThat(statsCount(BASKETBALL_STATS, owner, gameId)).isZero();
        assertThat(statsCount(BASKETBALL_STATS, editor, gameId)).isZero();
        assertThat(selfRemovals(gameId)).containsExactly(owner.id());
    }

    @Test
    void owner_leavesThemselvesOutOfARosterReplacement_recorded() {
        String gameId = scoredBasketball();
        Map<String, String> teams = teams(gameId);
        saveOwnStats(owner, "saveBasketballStats", gameId, "assists: 2");

        assertThat(mutationTypename(owner, rosterCall(teams.get("A"), "[]")))
                .isEqualTo("UpdateGameParticipantResponse");

        assertThat(roster(teams.get("A"))).isEmpty();
        assertThat(statsCount(BASKETBALL_STATS, owner, gameId)).isZero();
        assertThat(selfRemovals(gameId)).containsExactly(owner.id());
    }

    @Test
    void owner_deletesTheirOwnTeam_recorded() {
        String gameId = scoredBasketball();
        Map<String, String> teams = teams(gameId);
        saveOwnStats(owner, "saveBasketballStats", gameId, "assists: 2");

        assertThat(mutationTypename(
                        owner, "removeGameParticipant(input: { teamInstance: { id: %s } })".formatted(teams.get("A"))))
                .isEqualTo("RemoveGameParticipantResponse");

        assertThat(teams(gameId)).containsOnlyKeys("B");
        assertThat(statsCount(BASKETBALL_STATS, owner, gameId)).isZero();
        assertThat(selfRemovals(gameId)).containsExactly(owner.id());
    }

    @Test
    void owner_clearsTheirTeamWithUserIdsNull_statsGone_tagsGone_recorded() {
        String gameId = scoredBasketball();
        Map<String, String> teams = teams(gameId);
        Account editor = editorOn(gameId, teams.get("A"));
        saveOwnStats(owner, "saveBasketballStats", gameId, "assists: 2");
        saveOwnStats(editor, "saveBasketballStats", gameId, "assists: 4");
        jdbcTemplate.update(
                "INSERT INTO game_tag (game_id, user_id, tagged_by_id) VALUES (?, ?, ?)",
                Long.parseLong(gameId),
                editor.id(),
                owner.id());

        assertThat(mutationTypename(owner, rosterCall(teams.get("A"), "null")))
                .isEqualTo("UpdateGameParticipantResponse");

        assertThat(roster(teams.get("A"))).isEmpty();
        assertThat(statsCount(BASKETBALL_STATS, owner, gameId)).isZero();
        assertThat(statsCount(BASKETBALL_STATS, editor, gameId)).isZero();
        assertThat(countFor("game_tag", gameId)).isZero();
        assertThat(selfRemovals(gameId)).containsExactly(owner.id());
    }

    @Test
    void ownerLeft_thenAddsThemselvesBack_recordCleared() {
        String gameId = scoredBasketball();
        Map<String, String> teams = teams(gameId);
        assertThat(mutationTypename(owner, removeUserCall(teams.get("A"), owner)))
                .isEqualTo("RemoveUserFromTeamInstanceResponse");
        assertThat(selfRemovals(gameId)).containsExactly(owner.id());

        assertThat(mutationTypename(owner, addUserCall(teams.get("A"), owner)))
                .isEqualTo("AddUserToTeamInstanceResponse");

        assertThat(roster(teams.get("A"))).containsExactly(owner.id());
        assertThat(selfRemovals(gameId)).isEmpty();
    }

    @Test
    void ownerMovesThemselvesInTwoCalls_statsGone_recordClearedOnReturn() {
        String gameId = scoredBasketball();
        Map<String, String> teams = teams(gameId);
        saveOwnStats(owner, "saveBasketballStats", gameId, "assists: 2");

        assertThat(mutationTypename(owner, rosterCall(teams.get("A"), "[]")))
                .isEqualTo("UpdateGameParticipantResponse");
        assertThat(mutationTypename(owner, addUserCall(teams.get("B"), owner)))
                .isEqualTo("AddUserToTeamInstanceResponse");

        assertThat(roster(teams.get("B"))).containsExactly(owner.id());
        assertThat(statsCount(BASKETBALL_STATS, owner, gameId)).isZero();
        assertThat(selfRemovals(gameId)).isEmpty();
    }

    @Test
    void plannedGame_selfLeave_statsKept_noRecord() {
        String gameId = plannedBasketball();
        String teamId = (String) map(mutation(
                                owner,
                                "addGameParticipant(input: { teamInstance: { gameId: %s, name: \"Team\" } })"
                                        .formatted(gameId),
                                "... on AddGameParticipantResponse { participant { ... on TeamInstance { id } } }")
                        .get("participant"))
                .get("id");
        assertThat(mutationTypename(owner, addUserCall(teamId, owner))).isEqualTo("AddUserToTeamInstanceResponse");
        assertThat(mutationTypename(owner, "startGame(input: { id: %s })".formatted(gameId)))
                .isEqualTo("StartGameResponse");
        saveOwnStats(owner, "saveBasketballStats", gameId, "assists: 2");

        assertThat(mutationTypename(owner, removeUserCall(teamId, owner)))
                .isEqualTo("RemoveUserFromTeamInstanceResponse");

        assertThat(roster(teamId)).isEmpty();
        assertThat(statsCount(BASKETBALL_STATS, owner, gameId)).isOne();
        assertThat(selfRemovals(gameId)).isEmpty();
    }

    @Test
    void leaver_cannotSaveStatsAnymore() {
        String gameId = scoredBasketball();
        Map<String, String> teams = teams(gameId);
        assertThat(mutationTypename(owner, removeUserCall(teams.get("A"), owner)))
                .isEqualTo("RemoveUserFromTeamInstanceResponse");

        GraphQlTester.Response response = owner.tester()
                .document(
                        "mutation { saveBasketballStats(input: { userId: %s, gameId: %s, assists: 2 }) { __typename } }"
                                .formatted(owner.id(), gameId))
                .execute();

        List<ResponseError> errors = new ArrayList<>();
        response.errors().satisfy(errors::addAll);
        assertThat(errors)
                .extracting(error -> String.valueOf(error.getExtensions().get("classification")))
                .containsExactly("BAD_REQUEST");
        assertThat(statsCount(BASKETBALL_STATS, owner, gameId)).isZero();
    }

    private String scoredBasketball() {
        return logBasketball(owner, named("A", me(), guest("Cy")), named("B", guest("Di")), true);
    }

    private String plannedBasketball() {
        return owner.tester()
                .document("""
                        mutation {
                          createGame(input: { basketball: {
                            startDate: "2026-04-01T18:00:00Z",
                            metadata: { format: FIVE_ON_FIVE },
                            visibility: PUBLIC
                          }}) {
                            ... on CreateGameResponse { game { id } }
                          }
                        }
                        """)
                .execute()
                .path("createGame.game.id")
                .entity(String.class)
                .get();
    }

    private Account editor(String gameId) {
        Account editor = account("rgr-editor");
        assertThat(mutationTypename(
                        owner, "addGameEditor(input: { gameId: %s, userId: %s })".formatted(gameId, editor.id())))
                .isEqualTo("AddGameEditorResponse");
        return editor;
    }

    private Account editorOn(String gameId, String teamId) {
        Account editor = editor(gameId);
        assertThat(mutationTypename(editor, addUserCall(teamId, editor))).isEqualTo("AddUserToTeamInstanceResponse");
        return editor;
    }

    private Map<String, Object> removeSinglesRow(Long rowId) {
        return mutation(
                owner,
                "removeGameParticipant(input: { individual: { id: %s } })".formatted(rowId),
                "... on RemoveGameParticipantResponse { id }");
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

    private List<String> participantTypenames(String gameId) {
        Map<String, Object> response = owner.tester()
                .document("""
                        query {
                          game(id: %s) {
                            participants(first: 10) {
                              edges { node { ... on IndividualParticipant { participant { __typename } } } }
                            }
                          }
                        }
                        """.formatted(gameId))
                .execute()
                .returnResponse()
                .toMap();
        assertThat(response.get("errors")).isNull();
        List<?> edges = (List<?>) map(map(map(response.get("data")).get("game")).get("participants"))
                .get("edges");
        List<String> typenames = new ArrayList<>();
        for (Object edge : edges) {
            Map<String, Object> participant = map(map(map(edge).get("node")).get("participant"));
            typenames.add(participant == null ? null : (String) participant.get("__typename"));
        }
        return typenames;
    }

    private Long singlesRowOf(String gameId, Account player) {
        return jdbcTemplate.queryForObject(
                "SELECT id FROM individual_participant WHERE game_id = ? AND user_id = ?",
                Long.class,
                Long.parseLong(gameId),
                player.id());
    }

    private List<Map<String, Object>> setScores(Long rowId) {
        return jdbcTemplate.queryForList(
                "SELECT set_number, games_won FROM tennis_set_score WHERE tennis_individual_metadata_id = ?"
                        + " ORDER BY set_number",
                rowId);
    }

    private List<Long> roster(String teamId) {
        return jdbcTemplate.queryForList(
                "SELECT user_id FROM team_instance_members WHERE team_instance_id = ? ORDER BY user_id",
                Long.class,
                Long.parseLong(teamId));
    }

    private List<String> guestNames(String teamId) {
        return jdbcTemplate.queryForList(
                "SELECT g.display_name FROM team_instance_guests tg"
                        + " JOIN guest_participant g ON g.id = tg.guest_participant_id"
                        + " WHERE tg.team_instance_id = ?",
                String.class,
                Long.parseLong(teamId));
    }

    private Integer teamScore(String teamId) {
        return jdbcTemplate.queryForObject(
                "SELECT score FROM basketball_team_metadata WHERE team_instance_id = ?",
                Integer.class,
                Long.parseLong(teamId));
    }

    private List<Long> selfRemovals(String gameId) {
        return jdbcTemplate.queryForList(
                "SELECT user_id FROM game_self_removal WHERE game_id = ? ORDER BY user_id",
                Long.class,
                Long.parseLong(gameId));
    }

    private long statsCount(String table, Account player, String gameId) {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM " + table + " WHERE user_id = ? AND game_id = ?",
                Long.class,
                player.id(),
                Long.parseLong(gameId));
    }

    private long countFor(String table, String gameId) {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM " + table + " WHERE game_id = ?", Long.class, Long.parseLong(gameId));
    }

    private static String removeUserCall(String teamId, Account account) {
        return "removeUserFromTeamInstance(input: { teamInstanceId: %s, userId: %s })".formatted(teamId, account.id());
    }

    private static String addUserCall(String teamId, Account account) {
        return "addUserToTeamInstance(input: { teamInstanceId: %s, userId: %s })".formatted(teamId, account.id());
    }

    private static String rosterCall(String teamId, String userIds) {
        return "updateGameParticipant(input: { teamInstance: { id: %s, userIds: %s } })".formatted(teamId, userIds);
    }
}
