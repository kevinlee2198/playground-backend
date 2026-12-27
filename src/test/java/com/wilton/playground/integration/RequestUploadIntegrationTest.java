package com.wilton.playground.integration;

import static com.wilton.playground.integration.UploadTestFixtures.INPUT;
import static com.wilton.playground.integration.UploadTestFixtures.REFUSED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.util.List;
import java.util.Map;
import java.util.UUID;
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

class RequestUploadIntegrationTest extends AbstractIntegrationTest {

    private static final String UPLOAD_URL = "https://bucket.test/put";
    private static final String UNKNOWN_ID = "999999999";
    private static final String PROFILE_PICTURE = "userProfilePicture: { placeholder: true }";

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
    void stranger_publicGame_isRefused_noRow_noUrl() {
        String gameId = gameWithPlayer();
        startGame(owner, gameId);

        assertThat(requestUpload(stranger, gameMedia(gameId))).isEqualTo(REFUSED);

        assertThat(resourceRows()).isZero();
        verify(s3Presigner, never()).presignPutObject(any(PutObjectPresignRequest.class));
    }

    @Test
    void unreadablePrivateGame_isRefusedLikeAnUnknownOne() {
        String privateGameId = createBasketballGame(owner, "PRIVATE");
        startGame(owner, privateGameId);

        assertThat(requestUpload(stranger, gameMedia(privateGameId))).isEqualTo(REFUSED);
        assertThat(requestUpload(stranger, gameMedia(UNKNOWN_ID))).isEqualTo(REFUSED);

        assertThat(resourceRows()).isZero();
    }

    @Test
    void participant_scheduledGame_isRefused() {
        String gameId = gameWithPlayer();

        assertThat(requestUpload(player, gameMedia(gameId))).isEqualTo(REFUSED);

        assertThat(resourceRows()).isZero();
    }

    @Test
    void roomOfWhichCallerIsNotAMember_isRefusedLikeAnUnknownOne() {
        makeMutualFollows(owner, player);
        String roomId = createGroupChat(owner, playerId);

        assertThat(requestUpload(stranger, chatMedia(roomId))).isEqualTo(REFUSED);
        assertThat(requestUpload(stranger, chatMedia(UNKNOWN_ID))).isEqualTo(REFUSED);

        assertThat(resourceRows()).isZero();
    }

    @Test
    void readOnlyRoom_isRefused() {
        String roomId = readOnlyGroupRoom(owner);

        assertThat(requestUpload(owner, chatMedia(roomId))).isEqualTo(REFUSED);

        assertThat(resourceRows()).isZero();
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
        assertThat((String) limited.get("reference")).hasSize(36);
    }

    @Test
    void rejectedRequests_doNotConsumeRateLimit() {
        String gameId = gameWithPlayer();
        startGame(owner, gameId);

        for (int i = 0; i < 31; i++) {
            Map<String, Object> rejected =
                    request(player, gameMedia(gameId), "f.png", "image/png", 10L * 1024 * 1024 + 1);
            assertThat(rejected).isEqualTo(INPUT);
        }

        assertThat(requestUpload(player, gameMedia(gameId))).containsEntry("__typename", "RequestUploadResponse");
    }

    @Test
    void pdfAsProfilePicture_isInput() {
        assertThat(request(player, PROFILE_PICTURE, "f.pdf", "application/pdf", 1024L))
                .isEqualTo(INPUT);

        assertThat(resourceRows()).isZero();
    }

    @Test
    void svgOnChat_isInput() {
        makeMutualFollows(owner, player);
        String roomId = createGroupChat(owner, playerId);

        assertThat(request(owner, chatMedia(roomId), "f.svg", "image/svg+xml", 1024L))
                .isEqualTo(INPUT);

        assertThat(resourceRows()).isZero();
    }

    @Test
    void heicOnGame_isInput() {
        String gameId = gameWithPlayer();
        startGame(owner, gameId);

        assertThat(request(player, gameMedia(gameId), "f.heic", "image/heic", 1024L))
                .isEqualTo(INPUT);

        assertThat(resourceRows()).isZero();
    }

    @Test
    void oversizeImageOnGame_isInput() {
        String gameId = gameWithPlayer();
        startGame(owner, gameId);

        assertThat(request(player, gameMedia(gameId), "f.png", "image/png", 10L * 1024 * 1024 + 1))
                .isEqualTo(INPUT);

        assertThat(resourceRows()).isZero();
    }

    @Test
    void strangerWithPdf_privateGame_isRefused_notInput() {
        String gameId = createBasketballGame(owner, "PRIVATE");
        startGame(owner, gameId);

        assertThat(request(stranger, gameMedia(gameId), "f.pdf", "application/pdf", 1024L))
                .isEqualTo(REFUSED);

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
    void emptyFile_isInput_noRow() {
        assertThat(request(player, PROFILE_PICTURE, "f.png", "image/png", 0L)).isEqualTo(INPUT);

        assertThat(resourceRows()).isZero();
    }

    @Test
    void blankType_isInput_noRow() {
        assertThat(request(player, PROFILE_PICTURE, "f.png", " ", 1024L)).isEqualTo(INPUT);

        assertThat(resourceRows()).isZero();
    }

    @Test
    void overLongFilename_isStoredShortened() {
        Map<String, Object> result = request(player, PROFILE_PICTURE, "a".repeat(300) + ".png", "image/png", 1024L);

        assertThat(result).containsEntry("__typename", "RequestUploadResponse");
        assertThat(fixtures.filename((String) result.get("resourceId"))).isEqualTo("a".repeat(255));
    }

    @Test
    void blankFilename_isStoredAsUpload() {
        Map<String, Object> result = request(player, PROFILE_PICTURE, " ", "image/png", 1024L);

        assertThat(result).containsEntry("__typename", "RequestUploadResponse");
        assertThat(fixtures.filename((String) result.get("resourceId"))).isEqualTo("upload.png");
    }

    @Test
    void key_containsNoUserFilename() {
        String gameId = gameWithPlayer();
        startGame(owner, gameId);

        Map<String, Object> result = request(player, gameMedia(gameId), "secret-name.png", "image/png", 1024L);

        String key = fixtures.key((String) result.get("resourceId"));
        assertThat(key).doesNotContain("secret-name").matches("^game/" + gameId + "/[0-9a-f-]{36}\\.png$");
    }

    private Map<String, Object> requestUpload(HttpGraphQlTester tester, String contextLiteral) {
        return request(tester, contextLiteral, "f.png", "image/png", 1024L);
    }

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
                            ... on RateLimitedError { reference }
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
                          createGroupChat(input: { requestId: "%s", name: "Uploads", userIds: [%d] }) {
                            ... on CreateGroupChatResponse { chatRoom { id } }
                          }
                        }
                        """.formatted(UUID.randomUUID(), memberId))
                .execute()
                .path("createGroupChat.chatRoom.id")
                .entity(String.class)
                .get();
    }

    private String gameWithPlayer() {
        String gameId = createBasketballGame(owner, "PUBLIC");
        String teamId = owner.document("""
                        mutation {
                          addGameParticipant(input: { teamInstance: { requestId: "%s", gameId: %s, name: "Team A" } }) {
                            ... on AddGameParticipantResponse { participant { ... on TeamInstance { id } } }
                          }
                        }
                        """.formatted(UUID.randomUUID(), gameId))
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
                          createGame(input: {
                            requestId: "%s", sport: { basketball: { format: FIVE_ON_FIVE } },
                            localStart: "2026-04-01T18:00", timeZone: "UTC",
                            visibility: %s,
                            statEntryMode: OPEN
                          }) { ... on CreateGameResponse { game { id } } }
                        }
                        """.formatted(UUID.randomUUID(), visibility))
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
