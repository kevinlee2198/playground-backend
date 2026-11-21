package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * {@code Game.viewerCan} core capability flags. Every case runs through the real batch permission path and
 * Cerbos. The parity tests assert the contract that matters to the client: a flag that is true means the
 * matching mutation succeeds.
 */
class GameViewerCanIntegrationTest extends AbstractIntegrationTest {

    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");
    private static final String YOUTUBE_URL = "https://www.youtube.com/watch?v=dQw4w9WgXcQ";
    private static final List<String> FLAGS = List.of(
            "update",
            "delete",
            "start",
            "end",
            "cancel",
            "finalizeResults",
            "unfinalizeResults",
            "manageEditors",
            "invite",
            "enterStats",
            "enterOwnStats",
            "join",
            "leave",
            "addParticipants",
            "addMedia",
            "moderateMedia");

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private HttpGraphQlTester owner;
    private HttpGraphQlTester stranger;
    private HttpGraphQlTester player;
    private HttpGraphQlTester otherPlayer;
    private Long strangerId;
    private Long playerId;
    private Long otherPlayerId;

    @BeforeEach
    void setUpUsers() {
        owner = provisionedTester("vc-owner");
        stranger = provisionedTester("vc-stranger");
        player = provisionedTester("vc-player");
        otherPlayer = provisionedTester("vc-other-player");
        strangerId = getCurrentUserId(stranger);
        playerId = getCurrentUserId(player);
        otherPlayerId = getCurrentUserId(otherPlayer);
    }

    // -------------------------------------------------------------------------
    // Flag values
    // -------------------------------------------------------------------------

    @Test
    void owner_scheduledCasualGame() {
        String gameId = createBasketballGame(owner, "PUBLIC", "OPEN");
        addTeam(owner, gameId, "Team A");

        // addMedia is false: media can only be added while IN_PROGRESS or COMPLETE.
        assertOnlyTrue(
                viewerCan(owner, gameId),
                "update",
                "delete",
                "start",
                "cancel",
                "manageEditors",
                "invite",
                "enterStats",
                "join",
                "addParticipants",
                "moderateMedia");
    }

    @Test
    void stranger_publicGame_onlyJoinAndNothingElse() {
        String gameId = createBasketballGame(owner, "PUBLIC", "OPEN");
        addTeam(owner, gameId, "Team A");

        assertOnlyTrue(viewerCan(stranger, gameId), "join");
    }

    @Test
    void join_teamGameWithoutAnyTeam_false() {
        String gameId = createBasketballGame(owner, "PUBLIC", "OPEN");

        assertOnlyTrue(viewerCan(stranger, gameId));
    }

    @Test
    void addMedia_whileInProgressCompleteOrFinalized_inviteClosesOnceComplete() {
        String gameId = createBasketballGame(owner, "PUBLIC", "OPEN");
        assertThat(viewerCan(owner, gameId).get("addMedia")).isFalse();
        assertThat(viewerCan(owner, gameId).get("invite")).isTrue();

        startGame(owner, gameId);
        assertThat(viewerCan(owner, gameId).get("addMedia")).isTrue();
        assertThat(viewerCan(owner, gameId).get("invite")).isTrue();

        endGame(owner, gameId);
        assertThat(viewerCan(owner, gameId).get("addMedia")).isTrue();
        assertThat(viewerCan(owner, gameId).get("invite")).isFalse();

        assertTypename(
                owner, "finalizeGameResults(input: { id: %s })".formatted(gameId), "FinalizeGameResultsResponse");
        assertThat(viewerCan(owner, gameId).get("addMedia")).isTrue();
        assertThat(viewerCan(owner, gameId).get("invite")).isFalse();
    }

    @Test
    void anonymous_allFalse() {
        String gameId = createBasketballGame(owner, "PUBLIC", "OPEN");

        assertOnlyTrue(viewerCan(graphQlTester, gameId));
    }

    @Test
    void groupAdmin_groupGame_managerFlags() {
        GroupGame group = scheduledGroupGame();

        // Derived roles read principal attributes, so this fails if the batch call drops them.
        assertOnlyTrue(
                viewerCan(group.groupAdmin(), group.gameId()),
                "update",
                "start",
                "cancel",
                "enterStats",
                "join",
                "addParticipants");
    }

    @Test
    void leagueAdmin_leagueGame_managerFlags() {
        LeagueGame league = scheduledLeagueGame();

        assertOnlyTrue(
                viewerCan(league.orgAdmin(), league.gameId()),
                "update",
                "start",
                "cancel",
                "enterStats",
                "join",
                "addParticipants");
    }

    @Test
    void leagueAdmin_finalizedLeagueGame_enterStatsTrue() {
        LeagueGame league = scheduledLeagueGame();
        startEndFinalize(league.leagueOwner(), league.gameId());

        Map<String, Boolean> flags = viewerCan(league.orgAdmin(), league.gameId());

        assertThat(flags.get("enterStats")).isTrue();
        assertThat(flags.get("unfinalizeResults")).isTrue();
        assertThat(flags.get("join")).isFalse();
    }

    @Test
    void finalizedGame_joinFalse_unfinalizeTrueForOwner() {
        String gameId = createBasketballGame(owner, "PUBLIC", "OPEN");
        startEndFinalize(owner, gameId);

        Map<String, Boolean> ownerFlags = viewerCan(owner, gameId);
        assertThat(ownerFlags.get("unfinalizeResults")).isTrue();
        assertThat(ownerFlags.get("finalizeResults")).isFalse();
        assertThat(ownerFlags.get("join")).isFalse();
        assertThat(viewerCan(stranger, gameId).get("join")).isFalse();
    }

    @Test
    void cancelledPublicGame_gatedFlagsFalse_forOwnerAndStranger() {
        String gameId = createBasketballGame(owner, "PUBLIC", "OPEN");
        cancelGame(owner, gameId);

        for (HttpGraphQlTester viewer : List.of(owner, stranger)) {
            assertTerminalFlagsFalse(viewerCan(viewer, gameId));
        }
    }

    @Test
    void forfeitedLeagueGame_gatedFlagsFalse() {
        LeagueGame league = scheduledLeagueGame();
        String redsInstanceId = league.fixtures().teamInstanceId(league.gameId(), "Reds");
        league.leagueOwner()
                .document("""
                        mutation { forfeitGame(input: { gameId: "%s", winnerTeamInstanceId: "%s" }) {
                          __typename
                        } }
                        """.formatted(league.gameId(), redsInstanceId))
                .execute()
                .path("forfeitGame.__typename")
                .entity(String.class)
                .isEqualTo("ForfeitGameResponse");

        for (HttpGraphQlTester viewer : List.of(league.leagueOwner(), league.orgAdmin(), stranger)) {
            assertTerminalFlagsFalse(viewerCan(viewer, league.gameId()));
        }
    }

    @Test
    void openModeParticipant_enterStatsTrue_enterOwnStatsTrue() {
        String gameId = startedGameWithPlayers("OPEN");

        Map<String, Boolean> flags = viewerCan(player, gameId);

        assertThat(flags.get("enterStats")).isTrue();
        assertThat(flags.get("enterOwnStats")).isTrue();
    }

    @Test
    void selfReportParticipant_enterStatsFalse_enterOwnStatsTrue() {
        String gameId = startedGameWithPlayers("SELF_REPORT");

        Map<String, Boolean> flags = viewerCan(player, gameId);

        assertThat(flags.get("enterStats")).isFalse();
        assertThat(flags.get("enterOwnStats")).isTrue();
    }

    @Test
    void selfReportParticipant_finalized_bothFalse_ownerOnlyEnterStats() {
        String gameId = startedGameWithPlayers("SELF_REPORT");
        endAndFinalize(owner, gameId);

        Map<String, Boolean> participantFlags = viewerCan(player, gameId);
        assertThat(participantFlags.get("enterStats")).isFalse();
        assertThat(participantFlags.get("enterOwnStats")).isFalse();

        Map<String, Boolean> ownerFlags = viewerCan(owner, gameId);
        assertThat(ownerFlags.get("enterStats")).isTrue();
        // The owner is not a participant, so only enterStats applies to them.
        assertThat(ownerFlags.get("enterOwnStats")).isFalse();
    }

    // -------------------------------------------------------------------------
    // Parity: true flag => the mutation succeeds
    // -------------------------------------------------------------------------

    @Test
    void parity_start() {
        String gameId = createBasketballGame(owner, "PUBLIC", "OPEN");
        assertThat(viewerCan(owner, gameId).get("start")).isTrue();

        assertTypename(owner, "startGame(input: { id: %s })".formatted(gameId), "StartGameResponse");
    }

    @Test
    void parity_end() {
        String gameId = createBasketballGame(owner, "PUBLIC", "OPEN");
        startGame(owner, gameId);
        assertThat(viewerCan(owner, gameId).get("end")).isTrue();

        assertTypename(owner, "endGame(input: { id: %s })".formatted(gameId), "EndGameResponse");
    }

    @Test
    void parity_cancel() {
        String gameId = createBasketballGame(owner, "PUBLIC", "OPEN");
        assertThat(viewerCan(owner, gameId).get("cancel")).isTrue();

        assertTypename(owner, "cancelGame(input: { gameId: %s })".formatted(gameId), "CancelGameResponse");
    }

    @Test
    void parity_finalizeResults() {
        String gameId = createBasketballGame(owner, "PUBLIC", "OPEN");
        startGame(owner, gameId);
        endGame(owner, gameId);
        assertThat(viewerCan(owner, gameId).get("finalizeResults")).isTrue();

        assertTypename(
                owner, "finalizeGameResults(input: { id: %s })".formatted(gameId), "FinalizeGameResultsResponse");
    }

    @Test
    void parity_unfinalizeResults() {
        String gameId = createBasketballGame(owner, "PUBLIC", "OPEN");
        startEndFinalize(owner, gameId);
        assertThat(viewerCan(owner, gameId).get("unfinalizeResults")).isTrue();

        assertTypename(
                owner, "unfinalizeGameResults(input: { id: %s })".formatted(gameId), "UnfinalizeGameResultsResponse");
    }

    @Test
    void parity_update() {
        String gameId = createBasketballGame(owner, "PUBLIC", "OPEN");
        assertThat(viewerCan(owner, gameId).get("update")).isTrue();

        assertTypename(
                owner,
                "updateGame(input: { id: %s, description: \"edited\" })".formatted(gameId),
                "UpdateGameResponse");
    }

    @Test
    void parity_delete() {
        String gameId = createBasketballGame(owner, "PUBLIC", "OPEN");
        assertThat(viewerCan(owner, gameId).get("delete")).isTrue();

        assertTypename(owner, "deleteGame(input: { id: %s })".formatted(gameId), "DeleteGameResponse");
    }

    @Test
    void parity_manageEditors() {
        String gameId = createBasketballGame(owner, "PUBLIC", "OPEN");
        assertThat(viewerCan(owner, gameId).get("manageEditors")).isTrue();

        assertTypename(
                owner,
                "addGameEditor(input: { gameId: %s, userId: %d })".formatted(gameId, strangerId),
                "AddGameEditorResponse");
    }

    @Test
    void parity_invite() {
        String gameId = createBasketballGame(owner, "PRIVATE", "OPEN");
        assertThat(viewerCan(owner, gameId).get("invite")).isTrue();

        assertTypename(
                owner,
                "sendGameInvitation(input: { gameId: %s, userId: %d })".formatted(gameId, strangerId),
                "SendGameInvitationResponse");
    }

    @Test
    void parity_join() {
        String teamGameId = createBasketballGame(owner, "PUBLIC", "OPEN");
        String teamId = addTeam(owner, teamGameId, "Team A");
        assertThat(viewerCan(stranger, teamGameId).get("join")).isTrue();
        assertTypename(
                stranger,
                "addUserToTeamInstance(input: { teamInstanceId: %s, userId: %d })".formatted(teamId, strangerId),
                "AddUserToTeamInstanceResponse");
        assertThat(viewerCan(stranger, teamGameId).get("join")).isFalse();

        String individualGameId = createTennisSinglesGameAndGetId(owner);
        assertThat(viewerCan(player, individualGameId).get("join")).isTrue();
        assertTypename(
                player,
                "addGameParticipant(input: { individual: { gameId: %s, userId: %d } })"
                        .formatted(individualGameId, playerId),
                "AddGameParticipantResponse");
        assertThat(viewerCan(player, individualGameId).get("join")).isFalse();
    }

    /** On an active League, a rostered player who sees leave takes themself off their team. */
    @Test
    void parity_leave_teamGame() {
        LeagueGame league = scheduledLeagueGame();
        assertThat(viewerCan(player, league.gameId()).get("leave")).isTrue();

        String redsInstanceId = league.fixtures().teamInstanceId(league.gameId(), "Reds");
        assertTypename(
                player,
                "removeUserFromTeamInstance(input: { teamInstanceId: %s, userId: %d })"
                        .formatted(redsInstanceId, playerId),
                "RemoveUserFromTeamInstanceResponse");
        assertThat(viewerCan(player, league.gameId()).get("leave")).isFalse();
    }

    @Test
    void parity_leave_individualGame() {
        String gameId = createTennisSinglesGameAndGetId(owner);
        String participantId = player.document("""
                        mutation {
                          addGameParticipant(input: { individual: { gameId: %s, userId: %d } }) {
                            ... on AddGameParticipantResponse { participant { id } }
                          }
                        }
                        """.formatted(gameId, playerId))
                .execute()
                .path("addGameParticipant.participant.id")
                .entity(String.class)
                .get();
        assertThat(viewerCan(player, gameId).get("leave")).isTrue();

        assertTypename(
                player,
                "removeGameParticipant(input: { individual: { id: %s } })".formatted(participantId),
                "RemoveGameParticipantResponse");
        assertThat(viewerCan(player, gameId).get("leave")).isFalse();
    }

    @Test
    void parity_addParticipants() {
        String gameId = createBasketballGame(owner, "PUBLIC", "OPEN");
        assertThat(viewerCan(owner, gameId).get("addParticipants")).isTrue();

        assertTypename(
                owner,
                "addGameParticipant(input: { teamInstance: { gameId: %s, name: \"Team B\" } })".formatted(gameId),
                "AddGameParticipantResponse");
    }

    @Test
    void parity_addMedia() {
        String gameId = startedGameWithPlayers("OPEN");
        assertThat(viewerCan(player, gameId).get("addMedia")).isTrue();

        assertTypename(
                player,
                "addGameMediaLink(input: { gameId: %s, url: \"%s\" })".formatted(gameId, YOUTUBE_URL),
                "AddGameMediaLinkResponse");
    }

    @Test
    void parity_addMedia_onFinalizedGame() {
        String gameId = createBasketballGame(owner, "PUBLIC", "OPEN");
        startEndFinalize(owner, gameId);
        assertThat(viewerCan(owner, gameId).get("addMedia")).isTrue();

        assertTypename(
                owner,
                "addGameMediaLink(input: { gameId: %s, url: \"%s\" })".formatted(gameId, YOUTUBE_URL),
                "AddGameMediaLinkResponse");
    }

    @Test
    void parity_addMedia_onCancelledGame() {
        String gameId = createBasketballGame(owner, "PUBLIC", "OPEN");
        cancelGame(owner, gameId);
        assertThat(viewerCan(owner, gameId).get("addMedia")).isFalse();

        assertTypename(
                owner,
                "addGameMediaLink(input: { gameId: %s, url: \"%s\" })".formatted(gameId, YOUTUBE_URL),
                "GameNotInProgressError");
    }

    @Test
    void parity_moderateMedia() {
        String gameId = startedGameWithPlayers("OPEN");
        String mediaId = player.document("""
                        mutation { addGameMediaLink(input: { gameId: %s, url: "%s" }) {
                          ... on AddGameMediaLinkResponse { gameMedia { id } }
                        } }
                        """.formatted(gameId, YOUTUBE_URL))
                .execute()
                .path("addGameMediaLink.gameMedia.id")
                .entity(String.class)
                .get();
        assertThat(viewerCan(owner, gameId).get("moderateMedia")).isTrue();
        assertThat(viewerCan(otherPlayer, gameId).get("moderateMedia")).isFalse();

        assertTypename(owner, "deleteGameMedia(input: { id: %s })".formatted(mediaId), "DeleteGameMediaResponse");
    }

    @Test
    void parity_enterStats() {
        String gameId = startedGameWithPlayers("OPEN");
        assertThat(viewerCan(player, gameId).get("enterStats")).isTrue();
        assertTypename(player, saveAssists(otherPlayerId, gameId), "SaveBasketballStatsResponse");

        LeagueGame league = scheduledLeagueGame();
        league.leagueOwner()
                .document("mutation { startGame(input: { id: %s }) { __typename } }".formatted(league.gameId()))
                .execute()
                .path("startGame.__typename")
                .entity(String.class)
                .isEqualTo("StartGameResponse");
        assertThat(viewerCan(league.orgAdmin(), league.gameId()).get("enterStats"))
                .isTrue();
        assertTypename(league.orgAdmin(), saveAssists(playerId, league.gameId()), "SaveBasketballStatsResponse");
    }

    @Test
    void parity_enterOwnStats() {
        String gameId = startedGameWithPlayers("SELF_REPORT");
        Map<String, Boolean> flags = viewerCan(player, gameId);
        assertThat(flags.get("enterOwnStats")).isTrue();
        assertThat(flags.get("enterStats")).isFalse();

        assertTypename(player, saveAssists(playerId, gameId), "SaveBasketballStatsResponse");
        // enterStats is false precisely because writing another player's row is denied
        player.document("mutation { %s }".formatted(saveAssists(otherPlayerId, gameId) + " { __typename }"))
                .execute()
                .errors()
                .expect(error -> "FORBIDDEN".equals(error.getExtensions().get("classification")))
                .verify();
    }

    // -------------------------------------------------------------------------
    // A read-only game: its League is archived
    // -------------------------------------------------------------------------

    /** The game was started before the archive, so the archive leaves it IN_PROGRESS. */
    @Test
    void archivedLeague_owner_inProgressGame_refusedFlagsFalse_addMediaStillTrue() {
        LeagueGame league = scheduledLeagueGame();
        startGame(league.leagueOwner(), league.gameId());
        archive(league);

        assertOnlyTrue(viewerCan(league.leagueOwner(), league.gameId()), "manageEditors", "addMedia", "moderateMedia");
    }

    @Test
    void archivedLeague_rosteredPlayer_leaveFalse_activeLeague_leaveTrue() {
        LeagueGame league = pastLeagueGame();
        assertThat(viewerCan(player, league.gameId()).get("leave")).isTrue();

        archive(league);

        assertThat(viewerCan(player, league.gameId()).get("leave")).isFalse();
    }

    /** Mirrors the server's remove_user rule (D6): no player takes themself off a FINALIZED game. */
    @Test
    void finalizedGame_activeLeague_rosteredPlayer_leaveFalse() {
        LeagueGame league = scheduledLeagueGame();
        assertThat(viewerCan(player, league.gameId()).get("leave")).isTrue();

        startEndFinalize(league.leagueOwner(), league.gameId());

        assertThat(viewerCan(player, league.gameId()).get("leave")).isFalse();
        String redsInstanceId = league.fixtures().teamInstanceId(league.gameId(), "Reds");
        player.document(
                        "mutation { removeUserFromTeamInstance(input: { teamInstanceId: %s, userId: %d }) { __typename } }"
                                .formatted(redsInstanceId, playerId))
                .execute()
                .errors()
                .expect(error -> "FORBIDDEN".equals(error.getExtensions().get("classification")))
                .verify();
    }

    @Test
    void archivedLeague_stranger_publicGame_joinFalse() {
        LeagueGame league = pastLeagueGame();
        assertThat(viewerCan(stranger, league.gameId()).get("join")).isTrue();

        archive(league);

        assertOnlyTrue(viewerCan(stranger, league.gameId()));
    }

    @Test
    void parity_archivedLeague_startFalse_andStartGameReturnsGameReadOnlyError() {
        LeagueGame league = pastLeagueGame();
        archive(league);

        assertThat(viewerCan(league.leagueOwner(), league.gameId()).get("start"))
                .isFalse();
        assertTypename(
                league.leagueOwner(), "startGame(input: { id: %s })".formatted(league.gameId()), "GameReadOnlyError");
    }

    /** Guard: the game and viewer of the archived case above, on an active League. */
    @Test
    void activeLeague_flagsUnchanged() {
        LeagueGame league = scheduledLeagueGame();
        startGame(league.leagueOwner(), league.gameId());

        assertOnlyTrue(
                viewerCan(league.leagueOwner(), league.gameId()),
                "update",
                "delete",
                "end",
                "manageEditors",
                "invite",
                "enterStats",
                "join",
                "addParticipants",
                "addMedia",
                "moderateMedia");
    }

    /** Guard: a Group's archive does not make its games read-only yet, so the owner's flags stay as they were. */
    @Test
    void archivedGroup_groupGame_flagsUnchanged() {
        PastGroupGame group = groupGame();
        Map<String, Boolean> active = viewerCan(group.gameOwner(), group.gameId());
        assertThat(active).containsEntry("start", true).containsEntry("update", true);

        assertTypename(
                group.groupCreator(), "archiveGroup(groupId: %s)".formatted(group.groupId()), "ArchiveGroupResponse");

        Map<String, Boolean> archived = viewerCan(group.gameOwner(), group.gameId());
        for (String flag : List.of("start", "update", "join")) {
            assertThat(archived.get(flag)).as(flag).isEqualTo(active.get(flag));
        }
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private record GroupGame(HttpGraphQlTester groupAdmin, String gameId) {}

    private record PastGroupGame(
            HttpGraphQlTester groupCreator, HttpGraphQlTester gameOwner, String groupId, String gameId) {}

    private record LeagueGame(
            HttpGraphQlTester leagueOwner,
            HttpGraphQlTester orgAdmin,
            LeagueTestFixtures fixtures,
            String leagueId,
            String gameId) {}

    private Map<String, Boolean> viewerCan(GraphQlTester viewer, String gameId) {
        return viewer.document("query { game(id: %s) { viewerCan { %s } } }".formatted(gameId, String.join(" ", FLAGS)))
                .execute()
                .path("game.viewerCan")
                .entity(new ParameterizedTypeReference<Map<String, Boolean>>() {})
                .get();
    }

    private void assertOnlyTrue(Map<String, Boolean> flags, String... expectedTrue) {
        assertThat(flags.keySet()).containsExactlyInAnyOrderElementsOf(FLAGS);
        Set<String> actualTrue = flags.entrySet().stream()
                .filter(Map.Entry::getValue)
                .map(Map.Entry::getKey)
                .collect(Collectors.toSet());
        assertThat(actualTrue).containsExactlyInAnyOrder(expectedTrue);
    }

    private void assertTerminalFlagsFalse(Map<String, Boolean> flags) {
        for (String flag : List.of("join", "update", "delete", "invite", "addParticipants", "addMedia", "enterStats")) {
            assertThat(flags.get(flag)).as(flag).isFalse();
        }
    }

    private void assertTypename(HttpGraphQlTester tester, String mutationField, String expectedTypename) {
        String fieldName = mutationField.substring(0, mutationField.indexOf('('));
        tester.document("mutation { %s { __typename } }".formatted(mutationField))
                .execute()
                .path(fieldName + ".__typename")
                .entity(String.class)
                .isEqualTo(expectedTypename);
    }

    private String saveAssists(Long userId, String gameId) {
        return "saveBasketballStats(input: { userId: %d, gameId: %s, assists: 2 })".formatted(userId, gameId);
    }

    private String createBasketballGame(HttpGraphQlTester tester, String visibility, String statEntryMode) {
        return tester.document("""
                        mutation {
                          createGame(input: { basketball: {
                            startDate: "2026-04-01T18:00:00Z",
                            metadata: { format: FIVE_ON_FIVE },
                            visibility: %s,
                            statEntryMode: %s
                          }}) { ... on CreateGameResponse { game { id } } }
                        }
                        """.formatted(visibility, statEntryMode))
                .execute()
                .path("createGame.game.id")
                .entity(String.class)
                .get();
    }

    private String addTeam(HttpGraphQlTester tester, String gameId, String name) {
        return tester.document("""
                        mutation {
                          addGameParticipant(input: { teamInstance: { gameId: %s, name: "%s" } }) {
                            ... on AddGameParticipantResponse { participant { ... on TeamInstance { id } } }
                          }
                        }
                        """.formatted(gameId, name))
                .execute()
                .path("addGameParticipant.participant.id")
                .entity(String.class)
                .get();
    }

    /** A started basketball game in which {@code player} and {@code otherPlayer} are on one team. */
    private String startedGameWithPlayers(String statEntryMode) {
        String gameId = createBasketballGame(owner, "PUBLIC", statEntryMode);
        String teamId = addTeam(owner, gameId, "Team A");
        for (Long userId : List.of(playerId, otherPlayerId)) {
            assertTypename(
                    owner,
                    "addUserToTeamInstance(input: { teamInstanceId: %s, userId: %d })".formatted(teamId, userId),
                    "AddUserToTeamInstanceResponse");
        }
        startGame(owner, gameId);
        return gameId;
    }

    private void startGame(HttpGraphQlTester tester, String gameId) {
        assertTypename(tester, "startGame(input: { id: %s })".formatted(gameId), "StartGameResponse");
    }

    private void endGame(HttpGraphQlTester tester, String gameId) {
        assertTypename(tester, "endGame(input: { id: %s })".formatted(gameId), "EndGameResponse");
    }

    private void cancelGame(HttpGraphQlTester tester, String gameId) {
        assertTypename(tester, "cancelGame(input: { gameId: %s })".formatted(gameId), "CancelGameResponse");
    }

    private void endAndFinalize(HttpGraphQlTester tester, String gameId) {
        endGame(tester, gameId);
        assertTypename(
                tester, "finalizeGameResults(input: { id: %s })".formatted(gameId), "FinalizeGameResultsResponse");
    }

    private void startEndFinalize(HttpGraphQlTester tester, String gameId) {
        startGame(tester, gameId);
        endAndFinalize(tester, gameId);
    }

    /** A scheduled league game owned by the league creator; {@code orgAdmin} administers the league. */
    private LeagueGame scheduledLeagueGame() {
        return leagueGame(Instant.now().plus(3, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS));
    }

    /** Like {@link #scheduledLeagueGame()}, but its start date was a day ago, so an archive leaves it SCHEDULED. */
    private LeagueGame pastLeagueGame() {
        return leagueGame(Instant.now().minus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS));
    }

    /** {@code player} is rostered on Reds, and so on the game's Reds team instance. */
    private LeagueGame leagueGame(Instant startDate) {
        HttpGraphQlTester leagueOwner = provisionedTester("vc-league-owner");
        HttpGraphQlTester orgAdmin = provisionedTester("vc-org-admin");
        LeagueTestFixtures fixtures = new LeagueTestFixtures(leagueOwner);
        String orgId = fixtures.createOrganization("Viewer Can Org");
        fixtures.addOrgAdmin(orgId, getCurrentUserId(orgAdmin));
        String leagueId = fixtures.createLeague(orgId, "Viewer Can League", "PUBLIC");
        String seasonId = fixtures.createSeason(leagueId);
        String redsId = fixtures.createTeam(seasonId, "Reds");
        String bluesId = fixtures.createTeam(seasonId, "Blues");
        fixtures.addMember(leagueId, player, playerId);
        fixtures.rosterAndCaptain(redsId, fixtures.leaguePlayerId(leagueId, playerId), null);
        String gameId = fixtures.scheduleGame(leagueId, seasonId, redsId, bluesId, "PUBLIC", startDate);
        return new LeagueGame(leagueOwner, orgAdmin, fixtures, leagueId, gameId);
    }

    private void archive(LeagueGame league) {
        assertTypename(
                league.leagueOwner(),
                "archiveLeague(leagueId: %s)".formatted(league.leagueId()),
                "ArchiveLeagueResponse");
    }

    /**
     * The recipe of {@code ArchivedGameWriteFreezeIntegrationTest.groupGame()}: a group with one weekly BASKETBALL
     * series and {@code player} added; {@code player} answers YES for the first occurrence and materializes it, so
     * owns the game. The game is then moved a day into the past, so an archive of the group leaves it SCHEDULED.
     */
    private PastGroupGame groupGame() {
        HttpGraphQlTester creator = provisionedTester("vc-past-group-creator");
        GroupTestFixtures groups = new GroupTestFixtures(creator);
        String groupId = groups.createGroup("Past Pickup");
        String seriesId = groups.createGameSeries(groupId);
        groups.addGroupMember(groupId, playerId);
        LocalDate occurrenceDate = jdbcTemplate
                .queryForObject(
                        "select dtstart from game_series where id = ?", Timestamp.class, Long.parseLong(seriesId))
                .toInstant()
                .atZone(NEW_YORK)
                .toLocalDate();
        player.document("""
                        mutation { upsertOccurrenceRsvp(input: { seriesId: %s, occurrenceDate: "%s", answer: YES }) {
                          ... on UpsertOccurrenceRsvpResponse { rsvp { status } }
                        } }
                        """.formatted(seriesId, occurrenceDate))
                .execute()
                .path("upsertOccurrenceRsvp.rsvp.status")
                .entity(String.class)
                .isEqualTo("YES");
        String gameId = player.document("""
                        mutation { createGameFromSeriesOccurrence(input: { seriesId: %s, occurrenceDate: "%s" }) {
                          ... on CreateGameFromSeriesOccurrenceResponse { game { id } }
                        } }
                        """.formatted(seriesId, occurrenceDate))
                .execute()
                .path("createGameFromSeriesOccurrence.game.id")
                .entity(String.class)
                .get();
        jdbcTemplate.update(
                "update game set start_date = ? where id = ?",
                Timestamp.from(Instant.now().minus(1, ChronoUnit.DAYS)),
                Long.parseLong(gameId));
        return new PastGroupGame(creator, player, groupId, gameId);
    }

    /** A scheduled casual-group game materialized by a plain member; a second member is a group admin. */
    private GroupGame scheduledGroupGame() {
        HttpGraphQlTester creator = provisionedTester("vc-group-creator");
        HttpGraphQlTester groupOwner = provisionedTester("vc-group-owner");
        HttpGraphQlTester groupAdmin = provisionedTester("vc-group-admin");
        Long groupOwnerId = getCurrentUserId(groupOwner);
        Long groupAdminId = getCurrentUserId(groupAdmin);

        GroupTestFixtures groups = new GroupTestFixtures(creator);
        String groupId = groups.createGroup("Viewer Can Hoops");
        groups.addGroupMember(groupId, groupOwnerId);
        groups.addGroupMember(groupId, groupAdminId);
        groups.promoteToGroupAdmin(groupId, groupAdminId);

        LocalDate today = LocalDate.now(NEW_YORK);
        String dtstart = ZonedDateTime.of(today.minusWeeks(2), LocalTime.of(18, 0), NEW_YORK)
                .toInstant()
                .toString();
        String seriesId = creator.document("""
                        mutation {
                          createGameSeries(input: {
                            groupId: %s, name: "Weekly Run", recurrence: {}, dtstart: "%s",
                            durationMinutes: 90, sportType: BASKETBALL, locationName: "Rec Center",
                            gameDefaults: { basketball: { format: FIVE_ON_FIVE, periods: 4 } }
                          }) { ... on CreateGameSeriesResponse { series { id } } }
                        }
                        """.formatted(groupId, dtstart))
                .execute()
                .path("createGameSeries.series.id")
                .entity(String.class)
                .get();
        String gameId = groupOwner
                .document("""
                        mutation {
                          createGameFromSeriesOccurrence(input: { seriesId: %s, occurrenceDate: "%s" }) {
                            ... on CreateGameFromSeriesOccurrenceResponse { game { id } }
                          }
                        }
                        """.formatted(seriesId, today))
                .execute()
                .path("createGameFromSeriesOccurrence.game.id")
                .entity(String.class)
                .get();
        addTeam(groupOwner, gameId, "Team A");
        return new GroupGame(groupAdmin, gameId);
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }
}
