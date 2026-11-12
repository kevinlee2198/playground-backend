package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

/**
 * {@code requestUpload} target authorization through the real controller, service transaction, guards and
 * Cerbos: a refused target leaves no row and mints no URL, and typed errors survive the rollback.
 */
class RequestUploadIntegrationTest extends AbstractIntegrationTest {

    private static final String UPLOAD_URL = "https://bucket.test/put";
    private static final String UNKNOWN_ID = "999999999";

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
        owner = provisionedTester("ru-owner");
        player = provisionedTester("ru-player");
        stranger = provisionedTester("ru-stranger");
        playerId = getCurrentUserId(player);
    }

    @Test
    void participant_inProgressGame_getsUrl() {
        String gameId = gameWithPlayer();
        startGame(owner, gameId);

        Map<String, Object> result = requestUpload(player, gameMedia(gameId));

        assertThat(result).containsEntry("__typename", "RequestUploadResponse").containsEntry("uploadUrl", UPLOAD_URL);
        String resourceId = (String) result.get("resourceId");
        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
        assertThat(fixtures.ownerEntityId(resourceId)).isEqualTo(Long.valueOf(gameId));
    }

    @Test
    void presign_bindsDeclaredSizeCanonicalTypeAndWriteOnce() {
        String gameId = gameWithPlayer();
        startGame(owner, gameId);

        request(player, gameMedia(gameId), "f.png", "image/png", 2048L);

        ArgumentCaptor<PutObjectPresignRequest> captor = ArgumentCaptor.forClass(PutObjectPresignRequest.class);
        verify(s3Presigner).presignPutObject(captor.capture());
        PutObjectRequest put = captor.getValue().putObjectRequest();
        assertThat(put.contentLength()).isEqualTo(2048L);
        assertThat(put.contentType()).isEqualTo("image/png");
        assertThat(put.ifNoneMatch()).isEqualTo("*");
    }

    @Test
    @SuppressWarnings("unchecked")
    void jpgAlias_returnsCanonicalContentTypeHeader() {
        String gameId = gameWithPlayer();
        startGame(owner, gameId);

        Map<String, Object> result = request(player, gameMedia(gameId), "f.jpg", "image/jpg", 1024L);

        assertThat(result).containsEntry("__typename", "RequestUploadResponse");
        assertThat((List<Map<String, Object>>) result.get("uploadHeaders"))
                .contains(Map.of("name", "content-type", "value", "image/jpeg"));
    }

    @Test
    void owner_finalizedGame_getsUrl() {
        String gameId = createBasketballGame(owner, "PUBLIC");
        startGame(owner, gameId);
        assertTypename(owner, "endGame(input: { id: %s })".formatted(gameId), "EndGameResponse");
        assertTypename(
                owner, "finalizeGameResults(input: { id: %s })".formatted(gameId), "FinalizeGameResultsResponse");

        Map<String, Object> result = requestUpload(owner, gameMedia(gameId));

        assertThat(result).containsEntry("__typename", "RequestUploadResponse").containsEntry("uploadUrl", UPLOAD_URL);
    }

    @Test
    void stranger_publicGame_returnsUploadNotPermittedError_noRow() {
        String gameId = gameWithPlayer();
        startGame(owner, gameId);

        Map<String, Object> result = requestUpload(stranger, gameMedia(gameId));

        assertThat(result)
                .containsEntry("__typename", "UploadNotPermittedError")
                .containsEntry("message", "You don't have permission to change this.");
        assertThat(resourceRows()).isZero();
    }

    @Test
    void unknownGame_andUnreadablePrivateGame_returnIdenticalErrors() {
        String privateGameId = createBasketballGame(owner, "PRIVATE");
        startGame(owner, privateGameId);

        Map<String, Object> unknown = requestUpload(stranger, gameMedia(UNKNOWN_ID));
        Map<String, Object> unreadable = requestUpload(stranger, gameMedia(privateGameId));

        assertThat(unknown).containsEntry("__typename", "UploadTargetNotFoundError");
        assertThat(unreadable.get("__typename")).isEqualTo(unknown.get("__typename"));
        assertThat(unreadable.get("message")).isEqualTo(unknown.get("message"));
        assertThat(unknown).containsEntry("targetId", UNKNOWN_ID);
        assertThat(unreadable).containsEntry("targetId", privateGameId);
        assertThat(resourceRows()).isZero();
    }

    @Test
    void participant_scheduledGame_returnsInvalidInputError() {
        String gameId = gameWithPlayer();

        Map<String, Object> result = requestUpload(player, gameMedia(gameId));

        assertThat(result)
                .containsEntry("__typename", "InvalidInputError")
                .containsEntry("message", "Media can't be added to this game right now.")
                .containsEntry("field", null)
                .containsEntry("code", "TARGET_NOT_ACCEPTING_MEDIA");
        assertThat(resourceRows()).isZero();
    }

    @Test
    void nonMember_chatMedia_returnsUploadTargetNotFoundError() {
        String roomId = createGroupChat(owner, playerId);

        Map<String, Object> result = requestUpload(stranger, chatMedia(roomId));

        assertThat(result)
                .containsEntry("__typename", "UploadTargetNotFoundError")
                .containsEntry("targetId", roomId);
        assertThat(resourceRows()).isZero();
    }

    @Test
    void unknownRoom_andRoomOfWhichCallerIsNotAMember_returnIdenticalErrors() {
        String roomId = createGroupChat(owner, playerId);

        Map<String, Object> unknown = requestUpload(stranger, chatMedia(UNKNOWN_ID));
        Map<String, Object> notMember = requestUpload(stranger, chatMedia(roomId));

        assertThat(unknown).containsEntry("__typename", "UploadTargetNotFoundError");
        assertThat(notMember.get("__typename")).isEqualTo(unknown.get("__typename"));
        assertThat(notMember.get("message")).isEqualTo(unknown.get("message"));
        assertThat(resourceRows()).isZero();
    }

    @Test
    void member_readOnlyRoom_returnsInvalidInputError() {
        String roomId = readOnlyGroupRoom(owner);

        Map<String, Object> result = requestUpload(owner, chatMedia(roomId));

        assertThat(result)
                .containsEntry("__typename", "InvalidInputError")
                .containsEntry("message", "This conversation is read-only.")
                .containsEntry("field", null)
                .containsEntry("code", "TARGET_READ_ONLY");
        assertThat(resourceRows()).isZero();
    }

    @Test
    void nonMember_readOnlyRoom_returnsUploadTargetNotFoundError() {
        String roomId = readOnlyGroupRoom(owner);

        Map<String, Object> result = requestUpload(stranger, chatMedia(roomId));

        assertThat(result)
                .containsEntry("__typename", "UploadTargetNotFoundError")
                .containsEntry("targetId", roomId);
    }

    @Test
    void refusedRequest_presignsNothing() {
        String gameId = gameWithPlayer();
        startGame(owner, gameId);

        Map<String, Object> result = requestUpload(stranger, gameMedia(gameId));

        assertThat(result).containsEntry("__typename", "UploadNotPermittedError");
        verify(s3Presigner, never()).presignPutObject(any(PutObjectPresignRequest.class));
    }

    @Test
    void repeatedRequestsInAMinute_eventuallyReturnRateLimitedError() {
        String gameId = gameWithPlayer();
        startGame(owner, gameId);

        int succeeded = 0;
        Map<String, Object> limited = null;
        for (int i = 0; i < 40 && limited == null; i++) {
            Map<String, Object> result = requestUpload(player, gameMedia(gameId));
            if ("RateLimitedError".equals(result.get("__typename"))) {
                limited = result;
            } else {
                assertThat(result).containsEntry("__typename", "RequestUploadResponse");
                succeeded++;
            }
        }

        assertThat(succeeded).isGreaterThanOrEqualTo(30);
        assertThat(limited).isNotNull();
        assertThat(limited.get("retryAfterSeconds")).isInstanceOf(Integer.class);
        assertThat((Integer) limited.get("retryAfterSeconds")).isGreaterThanOrEqualTo(1);
    }

    @Test
    void rejectedRequests_doNotConsumeRateLimit() {
        String gameId = gameWithPlayer();
        startGame(owner, gameId);

        for (int i = 0; i < 31; i++) {
            Map<String, Object> rejected =
                    request(player, gameMedia(gameId), "f.png", "image/png", 10L * 1024 * 1024 + 1);
            assertThat(rejected).containsEntry("__typename", "InvalidInputError");
        }

        assertThat(requestUpload(player, gameMedia(gameId))).containsEntry("__typename", "RequestUploadResponse");
    }

    @Test
    void pdfAsProfilePicture_returnsUnsupportedFileType() {
        Map<String, Object> result =
                request(player, "userProfilePicture: { placeholder: true }", "f.pdf", "application/pdf", 1024L);

        assertFileRejected(result, "mimeType", "UNSUPPORTED_FILE_TYPE", "This file type can't be uploaded here.");
    }

    @Test
    void svgOnChat_returnsUnsupportedFileType() {
        String roomId = createGroupChat(owner, playerId);

        Map<String, Object> result = request(owner, chatMedia(roomId), "f.svg", "image/svg+xml", 1024L);

        assertFileRejected(result, "mimeType", "UNSUPPORTED_FILE_TYPE", "This file type can't be uploaded here.");
    }

    @Test
    void heicOnGame_returnsUnsupportedFileType() {
        String gameId = gameWithPlayer();
        startGame(owner, gameId);

        Map<String, Object> result = request(player, gameMedia(gameId), "f.heic", "image/heic", 1024L);

        assertFileRejected(result, "mimeType", "UNSUPPORTED_FILE_TYPE", "This file type can't be uploaded here.");
    }

    @Test
    void oversizeImageOnGame_returnsFileTooLarge() {
        String gameId = gameWithPlayer();
        startGame(owner, gameId);

        Map<String, Object> result = request(player, gameMedia(gameId), "f.png", "image/png", 10L * 1024 * 1024 + 1);

        assertFileRejected(result, "size", "FILE_TOO_LARGE", "This file is too large.");
    }

    @Test
    void strangerWithPdf_privateGame_getsTargetNotFound_notFileError() {
        String gameId = createBasketballGame(owner, "PRIVATE");
        startGame(owner, gameId);

        Map<String, Object> result = request(stranger, gameMedia(gameId), "f.pdf", "application/pdf", 1024L);

        assertThat(result)
                .containsEntry("__typename", "UploadTargetNotFoundError")
                .containsEntry("targetId", gameId);
        assertThat(resourceRows()).isZero();
    }

    @Test
    void filenameWithNulByte_isStoredSanitized_notInternalError() {
        String gameId = gameWithPlayer();
        startGame(owner, gameId);

        Map<String, Object> result = request(player, gameMedia(gameId), "a\u0000b.png", "image/png", 1024L);

        assertThat(result).containsEntry("__typename", "RequestUploadResponse");
        assertThat(fixtures.filename((String) result.get("resourceId"))).isEqualTo("ab.png");
    }

    @Test
    void key_containsNoUserFilename() {
        String gameId = gameWithPlayer();
        startGame(owner, gameId);

        Map<String, Object> result = request(player, gameMedia(gameId), "secret-name.png", "image/png", 1024L);

        String key = fixtures.key((String) result.get("resourceId"));
        assertThat(key).doesNotContain("secret-name").matches("^game/" + gameId + "/[0-9a-f-]{36}\\.png$");
    }

    // -------------------------------------------------------------------------
    // Helpers (game helpers mirror GameMediaUploadIntegrationTest)
    // -------------------------------------------------------------------------

    private Map<String, Object> requestUpload(HttpGraphQlTester tester, String contextLiteral) {
        return request(tester, contextLiteral, "f.png", "image/png", 1024L);
    }

    /** Sends the declared file as variables, so values are never inlined into the document. */
    @SuppressWarnings("unchecked")
    private Map<String, Object> request(
            HttpGraphQlTester tester, String contextLiteral, String filename, String mimeType, long size) {
        return tester.document("""
                        mutation($filename: String!, $mimeType: String!, $size: Long!) {
                          requestUpload(input: {
                            filename: $filename, mimeType: $mimeType, size: $size, context: { %s }
                          }) {
                            __typename
                            ... on RequestUploadResponse { uploadUrl uploadHeaders { name value } resourceId }
                            ... on Error { message }
                            ... on InvalidInputError { field code }
                            ... on UploadTargetNotFoundError { targetId }
                            ... on RateLimitedError { retryAfterSeconds }
                          }
                        }
                        """.formatted(contextLiteral))
                .variable("filename", filename)
                .variable("mimeType", mimeType)
                .variable("size", size)
                .execute()
                .errors()
                .verify()
                .path("requestUpload")
                .entity(Map.class)
                .get();
    }

    private void assertFileRejected(Map<String, Object> result, String field, String code, String message) {
        assertThat(result)
                .containsEntry("__typename", "InvalidInputError")
                .containsEntry("field", field)
                .containsEntry("code", code)
                .containsEntry("message", message);
        assertThat(resourceRows()).isZero();
    }

    private static String gameMedia(String gameId) {
        return "gameMedia: { gameId: %s }".formatted(gameId);
    }

    private static String chatMedia(String chatRoomId) {
        return "chatMedia: { chatRoomId: %s }".formatted(chatRoomId);
    }

    private int resourceRows() {
        Integer count = jdbcTemplate.queryForObject("select count(*) from resource_metadata", Integer.class);
        return count == null ? 0 : count;
    }

    /**
     * A casual-group room, read-only because V1's {@code chat_room_read_only_by_type} allows that only on
     * CASUAL_GROUP and LEAGUE rooms. {@code admin} creates the group and is the room's member.
     */
    private String readOnlyGroupRoom(HttpGraphQlTester admin) {
        admin.document("""
                        mutation {
                          createGroup(input: { name: "Read Only", timezone: "America/New_York" }) {
                            ... on CreateGroupResponse { group { id } }
                          }
                        }
                        """).execute().path("createGroup.group.id").hasValue();
        String roomId = onlyChatRoomId(admin);
        jdbcTemplate.update("update chat_room set read_only_at = now() where id = ?", Long.valueOf(roomId));
        return roomId;
    }

    private String onlyChatRoomId(HttpGraphQlTester tester) {
        return tester.document("query { chatRooms(first: 5) { edges { node { id } } } }")
                .execute()
                .path("chatRooms.edges[0].node.id")
                .entity(String.class)
                .get();
    }

    private String createGroupChat(HttpGraphQlTester creator, Long memberId) {
        return creator.document("""
                        mutation {
                          createGroupChat(input: { name: "Uploads", userIds: [%d] }) {
                            ... on CreateGroupChatResponse { chatRoom { id } }
                          }
                        }
                        """.formatted(memberId))
                .execute()
                .path("createGroupChat.chatRoom.id")
                .entity(String.class)
                .get();
    }

    /** A SCHEDULED public basketball game in which {@code player} is on the only team. */
    private String gameWithPlayer() {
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
