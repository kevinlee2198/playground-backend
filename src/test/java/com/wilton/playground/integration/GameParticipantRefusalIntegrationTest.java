package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

class GameParticipantRefusalIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String MISSING = "999999999";

    private Account owner;

    @BeforeEach
    void provisionTheOwner() {
        owner = account("participant-refusal-owner");
    }

    @ParameterizedTest
    @MethodSource({"callsThatAdd", "otherCalls"})
    void somethingThatDoesNotExist_isRefused(String call) {
        Places nowhere = new Places(MISSING, MISSING, MISSING, MISSING);

        assertRefused(owner, nowhere.in(call, owner.id()));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "removeGameParticipants(input: { teamInstances: { ids: [$team, %s] } })",
                "removeGameParticipants(input: { individuals: { ids: [$participant, %s] } })"
            })
    void removingOnesOwnNextToAMissingOrAHiddenOne_isRefusedTheSameWay_andNothingIsRemoved(String call) {
        Places own = places("PUBLIC");
        Account stranger = account("participant-refusal-stranger");
        Places hidden = places(stranger, "PRIVATE");
        String hiddenId = call.contains("$team") ? hidden.team() : hidden.participant();
        List<Map<String, Object>> before = savedPlayers();

        Map<String, Object> missing = refusalWithoutReference(owner, own.in(call.formatted(MISSING), owner.id()));

        assertThat(missing).containsEntry("__typename", "RefusedError");
        assertThat(refusalWithoutReference(owner, own.in(call.formatted(hiddenId), owner.id())))
                .isEqualTo(missing);
        assertThat(savedPlayers()).isEqualTo(before);
    }

    @ParameterizedTest
    @MethodSource({"callsThatAdd", "otherCalls"})
    void aHiddenGame_isRefused_andNothingIsSaved(String call) {
        Places hidden = places("PRIVATE");
        Account stranger = account("participant-refusal-stranger");
        List<Map<String, Object>> before = savedPlayers();

        assertRefused(stranger, hidden.in(call, stranger.id()));
        assertRefused(stranger, hidden.in(call, owner.id()));

        assertThat(savedPlayers()).isEqualTo(before);
    }

    @ParameterizedTest
    @MethodSource("callsThatAdd")
    void aBlockInEitherDirection_isAnsweredLikeAPersonWhoDoesNotExist(String call) {
        Places places = places("PUBLIC");
        Account blockedByOwner = account("participant-refusal-blocked");
        Account blockerOfOwner = account("participant-refusal-blocker");
        block(owner, blockedByOwner);
        block(blockerOfOwner, owner);
        List<Map<String, Object>> before = savedPlayers();

        Map<String, Object> missing = refusalWithoutReference(owner, places.in(call, Long.valueOf(MISSING)));

        assertThat(missing).containsEntry("__typename", "RefusedError");
        assertThat(refusalWithoutReference(owner, places.in(call, blockedByOwner.id())))
                .isEqualTo(missing);
        assertThat(refusalWithoutReference(owner, places.in(call, blockerOfOwner.id())))
                .isEqualTo(missing);
        assertThat(savedPlayers()).isEqualTo(before);
    }

    @Test
    void aBatchThatNamesOneTeamOrPlayerTwice_isRefused() {
        Places places = places("PUBLIC");
        List<Map<String, Object>> before = savedPlayers();

        assertRefused(
                owner,
                places.in(
                        "updateGameParticipants(input: { teamInstances: { teamInstances: [{ id: $team, name: \"A\" }, { id: $team, name: \"B\" }] } })",
                        owner.id()));
        assertRefused(
                owner,
                places.in(
                        "updateGameParticipants(input: { individuals: { individuals: [{ id: $participant }, { id: $participant }] } })",
                        owner.id()));

        assertThat(savedPlayers()).isEqualTo(before);
    }

    private static Stream<String> callsThatAdd() {
        return Stream.of(
                "addGameParticipant(input: { teamInstance: { requestId: \"$request\", gameId: $game, name: \"New\", userIds: [$user] } })",
                "addGameParticipant(input: { individual: { gameId: $singles, userId: $user } })",
                "addGameParticipants(input: { teamInstances: { gameId: $game, teamInstances: [{ name: \"New\", userIds: [$user] }] } })",
                "addGameParticipants(input: { individuals: { gameId: $singles, userIds: [$user] } })",
                "updateGameParticipant(input: { teamInstance: { id: $team, userIds: [$user] } })",
                "updateGameParticipants(input: { teamInstances: { teamInstances: [{ id: $team, userIds: [$user] }] } })",
                "addUserToTeamInstance(input: { teamInstanceId: $team, userId: $user })",
                "addUsersToTeamInstance(input: { teamInstanceId: $team, userIds: [$user] })");
    }

    private static Stream<String> otherCalls() {
        return Stream.of(
                "updateGameParticipant(input: { teamInstance: { id: $team, metadata: { basketball: { score: 9 } } } })",
                "updateGameParticipant(input: { individual: { id: $participant, metadata: { tennis: { setsWon: 1, sets: [] } } } })",
                "updateGameParticipants(input: { individuals: { individuals: [{ id: $participant, metadata: { tennis: { setsWon: 1, sets: [] } } }] } })",
                "removeGameParticipant(input: { teamInstance: { id: $team } })",
                "removeGameParticipant(input: { individual: { id: $participant } })",
                "removeGameParticipants(input: { teamInstances: { ids: [$team] } })",
                "removeGameParticipants(input: { individuals: { ids: [$participant] } })",
                "addGuestToTeamInstance(input: { teamInstanceId: $team, displayName: \"Dave\" })",
                "removeUserFromTeamInstance(input: { teamInstanceId: $team, userId: $user })",
                "removeUsersFromTeamInstance(input: { teamInstanceId: $team, userIds: [$user] })",
                "removeHiddenUserFromTeamInstance(input: { teamInstanceId: $team, hiddenUserId: \"nobody\" })");
    }

    private record Places(String game, String singles, String team, String participant) {

        private String in(String call, Long userId) {
            return call.replace("$request", UUID.randomUUID().toString())
                    .replace("$game", game)
                    .replace("$singles", singles)
                    .replace("$team", team)
                    .replace("$participant", participant)
                    .replace("$user", userId.toString());
        }
    }

    private Places places(String visibility) {
        return places(owner, visibility);
    }

    private static Places places(Account creator, String visibility) {
        String game = game(creator, "basketball", "FIVE_ON_FIVE", visibility);
        String singles = game(creator, "tennis", "SINGLES", visibility);
        String team = added(
                creator,
                "addGameParticipant(input: { teamInstance: { requestId: \"%s\", gameId: %s, name: \"Team\", userIds: [%s] } })"
                        .formatted(UUID.randomUUID(), game, creator.id()));
        String participant = added(
                creator,
                "addGameParticipant(input: { individual: { gameId: %s, userId: %s } })"
                        .formatted(singles, creator.id()));
        return new Places(game, singles, team, participant);
    }

    private static String game(Account creator, String sport, String format, String visibility) {
        Map<String, Object> created = mutation(
                creator,
                "createGame(input: { %s: { requestId: \"%s\", startDate: \"2026-04-01T18:00:00Z\", metadata: { format: %s }, visibility: %s } })"
                        .formatted(sport, UUID.randomUUID(), format, visibility),
                "... on CreateGameResponse { game { id } }");
        return (String) map(created.get("game")).get("id");
    }

    private static String added(Account creator, String call) {
        Map<String, Object> added = mutation(
                creator,
                call,
                "... on AddGameParticipantResponse { participant { ... on TeamInstance { id } ... on IndividualParticipant { id } } }");
        return (String) map(added.get("participant")).get("id");
    }

    private List<Map<String, Object>> savedPlayers() {
        return jdbcTemplate.queryForList("""
                SELECT t.game_id, t.name, m.user_id, b.score, r.revision,
                       (SELECT count(*) FROM team_instance_guests s WHERE s.team_instance_id = t.id) AS guests
                FROM team_instance t
                LEFT JOIN game_revision r ON r.game_id = t.game_id
                JOIN basketball_team_metadata b ON b.team_instance_id = t.id
                LEFT JOIN team_instance_members m ON m.team_instance_id = t.id
                UNION ALL
                SELECT i.game_id, NULL, i.user_id, b.sets_won, r.revision, 0
                FROM individual_participant i
                LEFT JOIN game_revision r ON r.game_id = i.game_id
                JOIN tennis_individual_metadata b ON b.individual_participant_id = i.id
                ORDER BY 1, 2, 3
                """);
    }
}
