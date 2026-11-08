package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.resource.service.impl.SniffFixtures;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/**
 * {@code confirmGameMediaUpload} through the real controller, service transaction and Cerbos: the
 * game is read-checked, {@code game_media:create}-checked and status-checked before the upload is
 * promoted, and every refusal leaves the resource REQUESTED with no {@code game_media} row.
 */
class GameMediaUploadIntegrationTest extends AbstractIntegrationTest {

    private static final String MIME = "image/png";

    @Autowired
    private S3Client s3Client;

    @Autowired
    private S3Presigner s3Presigner;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private UploadTestFixtures fixtures;
    private HttpGraphQlTester owner;
    private HttpGraphQlTester player;
    private HttpGraphQlTester stranger;
    private Long playerId;

    @BeforeEach
    void setUp() {
        fixtures = new UploadTestFixtures(s3Client, s3Presigner, jdbcTemplate);
        fixtures.stubPresign();
        fixtures.stubObjectPresent();
        owner = provisionedTester("gmu-owner");
        player = provisionedTester("gmu-player");
        stranger = provisionedTester("gmu-stranger");
        playerId = getCurrentUserId(player);
    }

    @Test
    void participant_confirmsOnInProgressGame_createsImageMedia() {
        String gameId = startedGameWithPlayer();
        String resourceId = requestGameUpload(player, gameId);

        assertThat(confirm(player, resourceId)).isEqualTo("ConfirmGameMediaUploadResponse");
        assertThat(fixtures.status(resourceId)).isEqualTo("PERMANENT");
        assertThat(mediaTypenames(player, gameId)).containsExactly("ImageMedia");
    }

    @Test
    void owner_confirmsOnFinalizedGame_succeeds() {
        String gameId = createBasketballGame(owner, "PUBLIC");
        startGame(owner, gameId);
        assertTypename(owner, "endGame(input: { id: %s })".formatted(gameId), "EndGameResponse");
        assertTypename(
                owner, "finalizeGameResults(input: { id: %s })".formatted(gameId), "FinalizeGameResultsResponse");
        String resourceId = requestGameUpload(owner, gameId);

        assertThat(confirm(owner, resourceId)).isEqualTo("ConfirmGameMediaUploadResponse");
        assertThat(gameMediaRows(gameId)).isEqualTo(1);
    }

    /** S1 exploit: a non-participant attaches uploaded bytes to someone else's game. */
    @Test
    void nonParticipant_publicGame_forbidden_noGameMediaRow_resourceStaysRequested() {
        String gameId = startedGameWithPlayer();
        String resourceId = seedGameUpload(stranger, gameId);

        stranger.document("mutation { confirmGameMediaUpload(input: { resourceId: %s }) { __typename } }"
                        .formatted(resourceId))
                .execute()
                .errors()
                .expect(error -> "FORBIDDEN".equals(error.getExtensions().get("classification")))
                .verify();

        verify(s3Client, never()).headObject(any(HeadObjectRequest.class));
        assertThat(gameMediaRows(gameId)).isZero();
        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
    }

    /** Ruling U1-R1: confirming another user's upload answers exactly like an unknown id. */
    @Test
    void nonUploader_confirmsOthersGameUpload_returnsResourceNotFoundError_noRow_staysRequested() {
        String gameId = startedGameWithPlayer();
        String resourceId = requestGameUpload(player, gameId);

        assertThat(fixtures.typename(stranger, "confirmGameMediaUpload", "resourceId: %s".formatted(resourceId)))
                .isEqualTo("ResourceNotFoundError");

        assertThat(gameMediaRows(gameId)).isZero();
        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
    }

    @Test
    void nonUploader_andUnknownId_getTheSameErrorMessage() {
        String gameId = startedGameWithPlayer();
        String resourceId = requestGameUpload(player, gameId);
        String unknownId = "999999999";

        String strangerMessage = fixtures.errorMessage(stranger, "confirmGameMediaUpload", "resourceId: " + resourceId);
        String unknownMessage = fixtures.errorMessage(stranger, "confirmGameMediaUpload", "resourceId: " + unknownId);

        assertThat(strangerMessage.replace(resourceId, "<id>")).isEqualTo(unknownMessage.replace(unknownId, "<id>"));
    }

    @Test
    void owner_confirmsOnCompleteGame_succeeds() {
        String gameId = createBasketballGame(owner, "PUBLIC");
        startGame(owner, gameId);
        assertTypename(owner, "endGame(input: { id: %s })".formatted(gameId), "EndGameResponse");
        assertThat(jdbcTemplate.queryForObject(
                        "select game_status from game where id = ?", String.class, Long.valueOf(gameId)))
                .isEqualTo("COMPLETE");
        String resourceId = requestGameUpload(owner, gameId);

        assertThat(confirm(owner, resourceId)).isEqualTo("ConfirmGameMediaUploadResponse");
        assertThat(gameMediaRows(gameId)).isEqualTo(1);
    }

    @Test
    void stranger_privateGame_returnsGameNotFoundError() {
        String gameId = createBasketballGame(owner, "PRIVATE");
        startGame(owner, gameId);
        String resourceId = seedGameUpload(stranger, gameId);

        assertThat(confirm(stranger, resourceId)).isEqualTo("GameNotFoundError");
        assertThat(gameMediaRows(gameId)).isZero();
        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
    }

    @Test
    void confirmGameMediaUpload_scheduledGame_thenStarted_retrySucceeds() {
        String gameId = createBasketballGame(owner, "PUBLIC");
        String resourceId = seedGameUpload(owner, gameId);

        assertThat(confirm(owner, resourceId)).isEqualTo("GameNotInProgressError");
        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");

        startGame(owner, gameId);
        assertThat(confirm(owner, resourceId)).isEqualTo("ConfirmGameMediaUploadResponse");
        assertThat(fixtures.status(resourceId)).isEqualTo("PERMANENT");
        assertThat(gameMediaRows(gameId)).isEqualTo(1);
    }

    @Test
    void cancelledGame_returnsGameNotInProgressError() {
        String gameId = createBasketballGame(owner, "PUBLIC");
        assertTypename(owner, "cancelGame(input: { gameId: %s })".formatted(gameId), "CancelGameResponse");
        String resourceId = seedGameUpload(owner, gameId);

        assertThat(confirm(owner, resourceId)).isEqualTo("GameNotInProgressError");
        verify(s3Client, never()).headObject(any(HeadObjectRequest.class));
        assertThat(gameMediaRows(gameId)).isZero();
        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
    }

    @Test
    void confirmGameMediaUpload_gameDeletedAfterRequest_returnsGameNotFoundError() {
        String gameId = createBasketballGame(owner, "PUBLIC");
        String resourceId = seedGameUpload(owner, gameId);
        assertTypename(owner, "deleteGame(input: { id: %s })".formatted(gameId), "DeleteGameResponse");

        assertThat(confirm(owner, resourceId)).isEqualTo("GameNotFoundError");
        assertThat(gameMediaRows(gameId)).isZero();
        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
    }

    /** S4-game: a USER row's owner entity is a user id, never a game id. */
    @Test
    void profilePictureResource_returnsResourceNotFoundError() {
        String resourceId = fixtures.requestUpload(player, "userProfilePicture: { placeholder: false }", MIME);

        assertThat(confirm(player, resourceId)).isEqualTo("ResourceNotFoundError");
        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
    }

    /** A CHAT_MEDIA row is not game media: the purpose gate answers not-found and leaves it untouched. */
    @Test
    void chatMediaResource_returnsResourceNotFoundError() {
        String roomId = player.document("""
                        mutation {
                          createGroupChat(input: { name: "Cross", userIds: [%d] }) {
                            ... on CreateGroupChatResponse { chatRoom { id } }
                          }
                        }
                        """.formatted(getCurrentUserId(owner)))
                .execute()
                .path("createGroupChat.chatRoom.id")
                .entity(String.class)
                .get();
        String resourceId = fixtures.requestUpload(player, "chatMedia: { chatRoomId: %s }".formatted(roomId), MIME);

        assertThat(confirm(player, resourceId)).isEqualTo("ResourceNotFoundError");
        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
        assertThat(fixtures.purpose(resourceId)).isEqualTo("CHAT_MEDIA");
    }

    /** S11 regression: no controller transaction turns a typed error into INTERNAL_ERROR. */
    @Test
    void unknownResourceId_returnsResourceNotFoundError() {
        assertThat(confirm(owner, "999999999")).isEqualTo("ResourceNotFoundError");
    }

    @Test
    void objectMissing_returnsNotUploaded_rowStaysRequested() {
        String gameId = startedGameWithPlayer();
        String resourceId = requestGameUpload(player, gameId);
        fixtures.stubObjectMissing();

        assertThat(fixtures.rejectionReason(player, "confirmGameMediaUpload", "resourceId: " + resourceId))
                .isEqualTo("NOT_UPLOADED");
        assertThat(gameMediaRows(gameId)).isZero();
        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
    }

    @Test
    void movBytesDeclaredMp4_createsVideoMedia_storedAsQuicktime() {
        String gameId = startedGameWithPlayer();
        String resourceId = fixtures.requestUpload(player, "gameMedia: { gameId: %s }".formatted(gameId), "video/mp4");
        fixtures.stubStoredObject(SniffFixtures.ftyp("qt  ", "qt  "), 1024);

        assertThat(confirm(player, resourceId)).isEqualTo("ConfirmGameMediaUploadResponse");

        assertThat(mediaTypenames(player, gameId)).containsExactly("VideoMedia");
        assertThat(jdbcTemplate.queryForObject(
                        "select mime_type from resource_metadata where id = ?", String.class, Long.valueOf(resourceId)))
                .isEqualTo("video/quicktime");
    }

    @Test
    void videoBytesDeclaredImage_returnsContentMismatch_noGameMedia() {
        String gameId = startedGameWithPlayer();
        String resourceId = requestGameUpload(player, gameId);
        String key = fixtures.key(resourceId);
        fixtures.stubStoredObject(SniffFixtures.ftyp("isom", "isom"), 1024);

        assertThat(fixtures.rejectionReason(player, "confirmGameMediaUpload", "resourceId: " + resourceId))
                .isEqualTo("CONTENT_MISMATCH");

        verify(s3Client).deleteObject(argThat((DeleteObjectRequest r) -> key.equals(r.key())));
        assertThat(gameMediaRows(gameId)).isZero();
        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
    }

    @Test
    void confirmGameMediaUpload_twice_secondReturnsResourceNotFound_oneGameMediaRow() {
        String gameId = startedGameWithPlayer();
        String resourceId = requestGameUpload(player, gameId);

        assertThat(confirm(player, resourceId)).isEqualTo("ConfirmGameMediaUploadResponse");
        assertThat(confirm(player, resourceId)).isEqualTo("ResourceNotFoundError");
        assertThat(gameMediaRows(gameId)).isEqualTo(1);
    }

    /** S2: the game owner may delete media a participant uploaded; the object goes after commit. */
    @Test
    void ownerDeletesParticipantsUploadedMedia_rowAndObjectRemoved() {
        String gameId = startedGameWithPlayer();
        String resourceId = requestGameUpload(player, gameId);
        assertThat(confirm(player, resourceId)).isEqualTo("ConfirmGameMediaUploadResponse");
        String key = fixtures.key(resourceId);

        assertThat(deleteGameMedia(owner, gameMediaId(gameId))).isEqualTo("DeleteGameMediaResponse");

        assertThat(gameMediaRows(gameId)).isZero();
        assertThat(resourceRows(resourceId)).isZero();
        verify(s3Client).deleteObject(argThat((DeleteObjectRequest r) -> key.equals(r.key())));
    }

    @Test
    void uploaderDeleteResource_onOwnConfirmedGameMedia_returnsResourceNotFoundError_mediaIntact() {
        String gameId = startedGameWithPlayer();
        String resourceId = requestGameUpload(player, gameId);
        assertThat(confirm(player, resourceId)).isEqualTo("ConfirmGameMediaUploadResponse");

        assertThat(fixtures.typename(player, "deleteResource", "resourceId: " + resourceId))
                .isEqualTo("ResourceNotFoundError");

        assertThat(gameMediaRows(gameId)).isEqualTo(1);
        assertThat(resourceRows(resourceId)).isEqualTo(1);
    }

    @Test
    void deleteGameMedia_s3DeleteFails_stillReturnsResponse() {
        String gameId = startedGameWithPlayer();
        String resourceId = requestGameUpload(player, gameId);
        assertThat(confirm(player, resourceId)).isEqualTo("ConfirmGameMediaUploadResponse");
        when(s3Client.deleteObject(any(DeleteObjectRequest.class))).thenThrow(SdkClientException.create("down"));

        assertThat(deleteGameMedia(owner, gameMediaId(gameId))).isEqualTo("DeleteGameMediaResponse");

        assertThat(gameMediaRows(gameId)).isZero();
        assertThat(resourceRows(resourceId)).isZero();
    }

    // -------------------------------------------------------------------------
    // Helpers (game helpers mirror GameViewerCanIntegrationTest)
    // -------------------------------------------------------------------------

    private String confirm(HttpGraphQlTester tester, String resourceId) {
        return fixtures.typename(tester, "confirmGameMediaUpload", "resourceId: " + resourceId);
    }

    private String requestGameUpload(HttpGraphQlTester tester, String gameId) {
        return fixtures.requestUpload(tester, "gameMedia: { gameId: %s }".formatted(gameId), MIME);
    }

    /** For setups {@code requestUpload} refuses: the confirm path must still refuse them on its own. */
    private String seedGameUpload(HttpGraphQlTester uploader, String gameId) {
        return fixtures.seedPendingUpload("GAME_MEDIA", Long.valueOf(gameId), getCurrentUserId(uploader), MIME);
    }

    private String deleteGameMedia(HttpGraphQlTester tester, String gameMediaId) {
        return fixtures.typename(tester, "deleteGameMedia", "id: " + gameMediaId);
    }

    private String gameMediaId(String gameId) {
        return String.valueOf(jdbcTemplate.queryForObject(
                "select id from game_media where game_id = ?", Long.class, Long.valueOf(gameId)));
    }

    private int resourceRows(String resourceId) {
        Integer count = jdbcTemplate.queryForObject(
                "select count(*) from resource_metadata where id = ?", Integer.class, Long.valueOf(resourceId));
        return count == null ? 0 : count;
    }

    private int gameMediaRows(String gameId) {
        Integer count = jdbcTemplate.queryForObject(
                "select count(*) from game_media where game_id = ?", Integer.class, Long.valueOf(gameId));
        return count == null ? 0 : count;
    }

    private List<String> mediaTypenames(HttpGraphQlTester tester, String gameId) {
        return tester.document("query { game(id: %s) { media(first: 10) { edges { node { __typename } } } } }"
                        .formatted(gameId))
                .execute()
                .path("game.media.edges[*].node.__typename")
                .entityList(String.class)
                .get();
    }

    /** A started public basketball game in which {@code player} is on the only team. */
    private String startedGameWithPlayer() {
        String gameId = createBasketballGame(owner, "PUBLIC");
        String teamId = owner.document("""
                        mutation {
                          addGameParticipant(input: { teamInstance: { gameId: %s, name: "Team A" } }) {
                            ... on AddGameParticipantResponse { participant { ... on TeamInstance { id } } }
                          }
                        }
                        """.formatted(gameId))
                .execute()
                .path("addGameParticipant.participant.id")
                .entity(String.class)
                .get();
        assertTypename(
                owner,
                "addUserToTeamInstance(input: { teamInstanceId: %s, userId: %d })".formatted(teamId, playerId),
                "AddUserToTeamInstanceResponse");
        startGame(owner, gameId);
        return gameId;
    }

    private String createBasketballGame(HttpGraphQlTester tester, String visibility) {
        return tester.document("""
                        mutation {
                          createGame(input: { basketball: {
                            startDate: "2026-04-01T18:00:00Z",
                            metadata: { format: FIVE_ON_FIVE },
                            visibility: %s,
                            statEntryMode: OPEN
                          }}) { ... on CreateGameResponse { game { id } } }
                        }
                        """.formatted(visibility))
                .execute()
                .path("createGame.game.id")
                .entity(String.class)
                .get();
    }

    private void startGame(HttpGraphQlTester tester, String gameId) {
        assertTypename(tester, "startGame(input: { id: %s })".formatted(gameId), "StartGameResponse");
    }

    private void assertTypename(HttpGraphQlTester tester, String mutationField, String expectedTypename) {
        String fieldName = mutationField.substring(0, mutationField.indexOf('('));
        tester.document("mutation { %s { __typename } }".formatted(mutationField))
                .execute()
                .path(fieldName + ".__typename")
                .entity(String.class)
                .isEqualTo(expectedTypename);
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }
}
