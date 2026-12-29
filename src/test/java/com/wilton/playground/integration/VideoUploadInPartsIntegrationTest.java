package com.wilton.playground.integration;

import static com.wilton.playground.integration.UploadTestFixtures.INPUT;
import static com.wilton.playground.integration.UploadTestFixtures.REFUSED;
import static com.wilton.playground.integration.UploadTestFixtures.answer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.wilton.playground.configuration.properties.PlaygroundConfigurationProperties;
import com.wilton.playground.resource.domain.FileFormat;
import com.wilton.playground.resource.job.StaleResourceCleanupJob;
import com.wilton.playground.resource.service.ResourceService;
import com.wilton.playground.resource.service.impl.SniffFixtures;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.CopyObjectRequest;
import software.amazon.awssdk.services.s3.model.CreateMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectsRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

@ExtendWith(OutputCaptureExtension.class)
class VideoUploadInPartsIntegrationTest extends AbstractIntegrationTest {

    private static final int PART_SIZE = 32 * 1024 * 1024;
    private static final int LAST_PART_SIZE = 7;
    private static final byte[] SHORT_VIDEO = SniffFixtures.ftyp("isom", "isom");
    private static final byte[] VIDEO = Arrays.copyOf(SHORT_VIDEO, PART_SIZE + LAST_PART_SIZE);
    private static final byte[] NOTHING = new byte[0];
    private static final String UNKNOWN_ID = "999999999";
    private static final String UPLOAD_FIELDS =
            "resourceId key uploadId size partSize storedParts { partNumber size eTag }";

    @Autowired
    private S3Client s3Client;

    @Autowired
    private S3Presigner s3Presigner;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ResourceService resourceService;

    @Autowired
    private PlaygroundConfigurationProperties configProperties;

    private UploadTestFixtures rows;
    private HttpGraphQlTester owner;
    private HttpGraphQlTester player;
    private Long playerId;
    private String gameId;

    @BeforeEach
    void setUp() {
        RealStorage.answerFor(s3Client, s3Presigner);
        rows = new UploadTestFixtures(s3Client, s3Presigner, jdbcTemplate);
        owner = provisionedTester("vup-owner");
        player = provisionedTester("vup-player");
        playerId = getCurrentUserId(player);
        gameId = startedGameWithPlayer();
    }

    @Test
    void aVideo_isSentInParts_goneOnWith_completed_andConfirmed() {
        Map<String, Object> upload = requested(player);
        String resourceId = (String) upload.get("resourceId");
        String key = (String) upload.get("key");
        assertThat(key).matches("^videos/original/game/" + gameId + "/[0-9a-f-]{36}\\.mp4$");
        assertThat(upload)
                .containsEntry("size", VIDEO.length)
                .containsEntry("partSize", PART_SIZE)
                .containsEntry("storedParts", List.of());

        sendPart(player, resourceId, 1);
        Map<String, Object> goneOnWith = videoUpload(player, resourceId);
        assertThat(goneOnWith).containsEntry("key", key).containsEntry("uploadId", upload.get("uploadId"));
        assertThat(storedParts(goneOnWith))
                .singleElement()
                .satisfies(
                        part -> assertThat(part).containsEntry("partNumber", 1).containsEntry("size", PART_SIZE));

        sendPart(player, resourceId, 2);
        complete(player, resourceId);
        Map<String, Object> first = rows.confirmedGameMedia(player, resourceId);
        Map<String, Object> repeat = rows.confirmedGameMedia(player, resourceId);

        assertThat(first).containsEntry("__typename", "ConfirmGameMediaUploadResponse");
        assertThat(repeat)
                .extractingByKey("gameMedia")
                .extracting("id")
                .isEqualTo(gameMedia(first).get("id"));
        assertThat(gameMediaRows()).isEqualTo(1);
        assertThat(rows.status(resourceId)).isEqualTo("PERMANENT");
        awaitEventPublicationsDrained();
        assertThat(RealStorage.files()).contains(key);
        verify(s3Client, never()).copyObject(any(CopyObjectRequest.class));
        assertThat(RealStorage.send("GET", (String) gameMedia(first).get("url"), NOTHING)
                        .body())
                .hasSize(VIDEO.length);
    }

    @Test
    void aVideoInAChat_isSentInParts_andGoesWithItsMessage() {
        makeMutualFollows(owner, player);
        String roomId = owner.document("""
                        mutation {
                          createGroupChat(input: { requestId: "%s", name: "Videos", userIds: [%d] }) {
                            ... on CreateGroupChatResponse { chatRoom { id } }
                          }
                        }
                        """.formatted(UUID.randomUUID(), playerId))
                .execute()
                .path("createGroupChat.chatRoom.id")
                .entity(String.class)
                .get();
        String resourceId =
                resourceId(requested(player, "chatMedia: { chatRoomId: %s }".formatted(roomId), SHORT_VIDEO.length));
        assertThat(RealStorage.send("PUT", signedPart(player, resourceId, 1), SHORT_VIDEO)
                        .statusCode())
                .isEqualTo(200);
        complete(player, resourceId);

        assertThat(rows.typename(
                        player,
                        "sendChatMessage",
                        "mediaMessage: { requestId: \"%s\", chatRoomId: %s, resourceId: %s }"
                                .formatted(UUID.randomUUID(), roomId, resourceId)))
                .isEqualTo("SendChatMessageResponse");

        assertThat(rows.status(resourceId)).isEqualTo("PERMANENT");
        awaitEventPublicationsDrained();
        assertThat(RealStorage.files()).contains(rows.key(resourceId));
    }

    @Test
    void somebodyElse_cannotSignOrSeeOrRemove_andLearnsNothing() {
        String resourceId = resourceId(requested(player));

        for (String id : List.of(resourceId, UNKNOWN_ID)) {
            assertThat(signPart(owner, id, 1)).isEqualTo(REFUSED);
            assertThat(signCompletion(owner, id)).isEqualTo(REFUSED);
            assertThat(remove(owner, id)).isEqualTo(REFUSED);
            assertThat(videoUpload(owner, id)).isNull();
        }

        assertThat(signPart(player, resourceId, 1)).containsEntry("__typename", "SignVideoUploadResponse");
        assertThat(videoUpload(player, resourceId)).isNotNull();
    }

    @Test
    void theUploaderWhoLeftTheGame_isRefusedLikeForAnUnknownUpload_butMayRemoveWhatTheySent() {
        Map<String, Object> upload = requested(player);
        String resourceId = resourceId(upload);
        Long teamId = rosters.sideOrNull(playerId, Long.valueOf(gameId));
        assertThat(rows.typename(
                        player,
                        "removeUserFromTeamInstance",
                        "teamInstanceId: %d, userId: %d".formatted(teamId, playerId)))
                .isEqualTo("RemoveUserFromTeamInstanceResponse");

        assertThat(signPart(player, resourceId, 1)).isEqualTo(REFUSED);
        assertThat(signCompletion(player, resourceId)).isEqualTo(REFUSED);
        assertThat(videoUpload(player, resourceId)).isNull();

        assertThat(remove(player, resourceId)).containsEntry("__typename", "DeleteResourceResponse");
    }

    @Test
    void aFinishedUpload_isRefusedLikeAnUnknownOne() {
        String resourceId = resourceId(requested(player));
        sendWhole(resourceId);
        assertThat(rows.confirmedGameMedia(player, resourceId))
                .containsEntry("__typename", "ConfirmGameMediaUploadResponse");

        assertThat(signPart(player, resourceId, 1)).isEqualTo(REFUSED);
        assertThat(signCompletion(player, resourceId)).isEqualTo(REFUSED);
        assertThat(remove(player, resourceId)).isEqualTo(REFUSED);
        assertThat(videoUpload(player, resourceId)).isNull();
    }

    @Test
    void anUploadThatIsNotInParts_isRefusedLikeAnUnknownOne() {
        String resourceId = rows.seedPendingUpload("GAME_MEDIA", Long.valueOf(gameId), playerId, FileFormat.MP4);

        assertThat(signPart(player, resourceId, 1)).isEqualTo(REFUSED);
        assertThat(signCompletion(player, resourceId)).isEqualTo(REFUSED);
        assertThat(remove(player, resourceId)).isEqualTo(REFUSED);
        assertThat(videoUpload(player, resourceId)).isNull();
    }

    @Test
    void aPartOfAnotherLength_isRefusedByStorage() {
        String resourceId = resourceId(requested(player));
        String lastPart = signedPart(player, resourceId, 2);

        assertThat(RealStorage.send("PUT", lastPart, new byte[LAST_PART_SIZE - 1])
                        .statusCode())
                .isEqualTo(403);
        assertThat(RealStorage.send("PUT", lastPart, new byte[LAST_PART_SIZE + 1])
                        .statusCode())
                .isEqualTo(403);
        assertThat(storedParts(videoUpload(player, resourceId))).isEmpty();

        assertThat(RealStorage.send("PUT", lastPart, new byte[LAST_PART_SIZE]).statusCode())
                .isEqualTo(200);
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 0, 3})
    void aPartTheVideoDoesNotHave_isInput(int partNumber) {
        assertThat(signPart(player, resourceId(requested(player)), partNumber)).isEqualTo(INPUT);
    }

    @Test
    void noSignedAddress_throwsPartsAway() {
        Map<String, Object> upload = requested(player);
        String resourceId = resourceId(upload);
        sendPart(player, resourceId, 1);

        for (String url : List.of(signedPart(player, resourceId, 1), signedCompletion(player, resourceId))) {
            assertThat(RealStorage.send("DELETE", url, NOTHING).statusCode()).isIn(403, 405);
        }

        assertThat(storedParts(videoUpload(player, resourceId))).hasSize(1);
        assertThat(RealStorage.unfinishedUploads()).contains((String) upload.get("key"));
    }

    @Test
    void confirmingBeforeEveryPartIsPutTogether_makesNothing_andKeepsWhatWasSent() {
        String resourceId = resourceId(requested(player));
        sendPart(player, resourceId, 1);

        rows.assertInternalError(player, "confirmGameMediaUpload", "resourceId: " + resourceId);

        assertThat(gameMediaRows()).isZero();
        assertThat(rows.status(resourceId)).isEqualTo("REQUESTED");
        assertThat(storedParts(videoUpload(player, resourceId))).hasSize(1);
    }

    @Test
    void aVideoPutTogetherWithAPartMissing_isInput_andNothingIsMade() {
        Map<String, Object> upload = requested(player);
        String resourceId = resourceId(upload);
        sendPart(player, resourceId, 1);
        complete(player, resourceId);

        assertThat(rows.confirmedGameMedia(player, resourceId)).isEqualTo(INPUT);

        assertThat(gameMediaRows()).isZero();
        assertThat(rows.status(resourceId)).isEqualTo("REQUESTED");
        assertThat(RealStorage.files()).doesNotContain((String) upload.get("key"));
    }

    @Test
    void aFileThatIsNoVideo_isInput_andIsRemoved() {
        Map<String, Object> upload = requested(player, gameMedia(), 7);
        String resourceId = resourceId(upload);
        assertThat(RealStorage.send("PUT", signedPart(player, resourceId, 1), new byte[7])
                        .statusCode())
                .isEqualTo(200);
        complete(player, resourceId);

        assertThat(rows.confirmedGameMedia(player, resourceId)).isEqualTo(INPUT);

        assertThat(gameMediaRows()).isZero();
        assertThat(RealStorage.files()).doesNotContain((String) upload.get("key"));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void remove_throwsAwayWhatWasSent_alsoWhenItWasJustCompleted(boolean completed) {
        Map<String, Object> upload = requested(player);
        String resourceId = resourceId(upload);
        String lastPart = signedPart(player, resourceId, 2);
        sendPart(player, resourceId, 1);
        if (completed) {
            sendPart(player, resourceId, 2);
            complete(player, resourceId);
        }

        assertThat(remove(player, resourceId)).containsEntry("__typename", "DeleteResourceResponse");
        awaitEventPublicationsDrained();

        assertNothingIsLeftOf(upload);
        assertThat(RealStorage.send("PUT", lastPart, new byte[LAST_PART_SIZE]).statusCode())
                .isEqualTo(404);
        assertThat(remove(player, resourceId)).isEqualTo(REFUSED);
    }

    @Test
    void aVideoThatStoragePutsTogetherAfterItWasRemoved_isGoneAfterTheNextNight() throws Exception {
        Map<String, Object> upload = requested(player);
        remove(player, resourceId(upload));
        awaitEventPublicationsDrained();
        RealStorage.store((String) upload.get("key"), SHORT_VIDEO);

        new StaleResourceCleanupJob(resourceService, configProperties).execute(null);
        assertThat(rows.status(resourceId(upload)))
                .as("Storage may still be putting it together")
                .isEqualTo("REMOVED");

        jdbcTemplate.update(
                "update resource_metadata set last_modified_date = now() - interval '5 hours' where id = ?",
                Long.valueOf(resourceId(upload)));
        new StaleResourceCleanupJob(resourceService, configProperties).execute(null);
        awaitEventPublicationsDrained();

        assertNothingIsLeftOf(upload);
        assertThat(jdbcTemplate.queryForObject("select count(*) from resource_metadata", Integer.class))
                .isZero();
    }

    @Test
    void anUnfinishedUpload_isRemovedAfterSevenDays_notAfterAnHour() throws Exception {
        Map<String, Object> old = requested(player);
        Map<String, Object> younger = requested(player);
        sendPart(player, resourceId(old), 1);
        sendPart(player, resourceId(younger), 1);
        begin(old, Duration.ofDays(7).plusMinutes(5));
        begin(younger, Duration.ofDays(7).minusMinutes(5));

        new StaleResourceCleanupJob(resourceService, configProperties).execute(null);
        awaitEventPublicationsDrained();

        assertNothingIsLeftOf(old);
        assertThat(storedParts(videoUpload(player, resourceId(younger)))).hasSize(1);
    }

    @Test
    void anUnfinishedUpload_isRemoved_alsoOnANightWhenOtherFilesCannotBeRemoved() {
        Map<String, Object> old = requested(player);
        sendPart(player, resourceId(old), 1);
        begin(old, Duration.ofDays(8));
        String photo = rows.seedPendingUpload("GAME_MEDIA", Long.valueOf(gameId), playerId, FileFormat.PNG);
        begin(Map.of("resourceId", photo), Duration.ofDays(1));
        doThrow(SdkClientException.create("no answer")).when(s3Client).deleteObjects(any(DeleteObjectsRequest.class));

        assertThatThrownBy(() -> new StaleResourceCleanupJob(resourceService, configProperties).execute(null))
                .isInstanceOf(SdkClientException.class);
        awaitEventPublicationsDrained();

        assertNothingIsLeftOf(old);
    }

    @Test
    void aConfirmedVideo_staysAfterSevenDays() throws Exception {
        Map<String, Object> upload = requested(player);
        sendWhole(resourceId(upload));
        rows.confirmedGameMedia(player, resourceId(upload));
        begin(upload, Duration.ofDays(8));

        new StaleResourceCleanupJob(resourceService, configProperties).execute(null);
        awaitEventPublicationsDrained();

        assertThat(RealStorage.files()).contains((String) upload.get("key"));
        assertThat(gameMediaRows()).isEqualTo(1);
    }

    @ParameterizedTest
    @CsvSource({"image/png, 1024", "video/mp4, 0", "video/mp4, 104857601", "video/x-matroska, 1024"})
    void whatIsNotAVideoOfAnAcceptedSize_isInput_andOpensNothing(String mimeType, long size) {
        assertThat(request(player, gameMedia(), mimeType, size)).isEqualTo(INPUT);

        assertThat(jdbcTemplate.queryForObject("select count(*) from resource_metadata", Integer.class))
                .isZero();
        verify(s3Client, never()).createMultipartUpload(any(CreateMultipartUploadRequest.class));
    }

    @Test
    void whoMayNotAddToTheGame_isRefused() {
        HttpGraphQlTester stranger = provisionedTester("vup-stranger");

        assertThat(request(stranger, gameMedia(), "video/mp4", 1024)).isEqualTo(REFUSED);
        assertThat(request(stranger, "gameMedia: { gameId: %s }".formatted(UNKNOWN_ID), "video/mp4", 1024))
                .isEqualTo(REFUSED);
    }

    @Test
    void logsHoldNoKey_noUploadId_andNoSignedAddress(CapturedOutput output) {
        Map<String, Object> upload = requested(player);
        String resourceId = resourceId(upload);
        sendPart(player, resourceId, 1);
        rows.assertInternalError(player, "confirmGameMediaUpload", "resourceId: " + resourceId);
        signPart(owner, resourceId, 1);
        complete(player, resourceId);
        rows.confirmedGameMedia(player, resourceId);
        remove(player, resourceId);
        awaitEventPublicationsDrained();

        assertThat(output)
                .contains("upload_size_mismatch")
                .doesNotContain((String) upload.get("key"))
                .doesNotContain((String) upload.get("uploadId"))
                .doesNotContain("X-Amz-Signature");
    }

    private void assertNothingIsLeftOf(Map<String, Object> upload) {
        String key = (String) upload.get("key");
        assertThat(RealStorage.unfinishedUploads()).doesNotContain(key);
        assertThat(RealStorage.files()).doesNotContain(key);
        assertThat(jdbcTemplate.queryForObject(
                        "select count(*) from resource_metadata where key = ? and resource_status <> 'REMOVED'",
                        Integer.class,
                        key))
                .isZero();
    }

    private void begin(Map<String, Object> upload, Duration ago) {
        jdbcTemplate.update(
                "update resource_metadata set created_date = now() - make_interval(secs => ?) where id = ?",
                ago.toSeconds(),
                Long.valueOf(resourceId(upload)));
    }

    private void sendWhole(String resourceId) {
        sendPart(player, resourceId, 1);
        sendPart(player, resourceId, 2);
        complete(player, resourceId);
    }

    private void sendPart(HttpGraphQlTester tester, String resourceId, int partNumber) {
        int start = (partNumber - 1) * PART_SIZE;
        byte[] part = Arrays.copyOfRange(VIDEO, start, Math.min(start + PART_SIZE, VIDEO.length));
        assertThat(RealStorage.send("PUT", signedPart(tester, resourceId, partNumber), part)
                        .statusCode())
                .isEqualTo(200);
    }

    private void complete(HttpGraphQlTester tester, String resourceId) {
        StringBuilder parts = new StringBuilder("<CompleteMultipartUpload>");
        storedParts(videoUpload(tester, resourceId))
                .forEach(part -> parts.append("<Part><PartNumber>%s</PartNumber><ETag>%s</ETag></Part>"
                        .formatted(part.get("partNumber"), part.get("eTag"))));
        parts.append("</CompleteMultipartUpload>");
        assertThat(RealStorage.send(
                                "POST",
                                signedCompletion(tester, resourceId),
                                parts.toString().getBytes())
                        .statusCode())
                .isEqualTo(200);
    }

    private Map<String, Object> requested(HttpGraphQlTester tester) {
        return requested(tester, gameMedia(), VIDEO.length);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> requested(HttpGraphQlTester tester, String context, long size) {
        Map<String, Object> answer = request(tester, context, "video/mp4", size);
        assertThat(answer).containsEntry("__typename", "RequestVideoUploadResponse");
        return (Map<String, Object>) answer.get("videoUpload");
    }

    private static String resourceId(Map<String, Object> upload) {
        return (String) upload.get("resourceId");
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> storedParts(Map<String, Object> upload) {
        return (List<Map<String, Object>>) upload.get("storedParts");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> gameMedia(Map<String, Object> confirmed) {
        return (Map<String, Object>) confirmed.get("gameMedia");
    }

    private String gameMedia() {
        return "gameMedia: { gameId: %s }".formatted(gameId);
    }

    private static Map<String, Object> request(HttpGraphQlTester tester, String context, String mimeType, long size) {
        return answer(
                tester,
                "requestUpload",
                "mimeType: \"%s\", size: %d, context: { %s }, inParts: true".formatted(mimeType, size, context),
                "RequestVideoUploadResponse { videoUpload { %s } }".formatted(UPLOAD_FIELDS));
    }

    private static Map<String, Object> signPart(HttpGraphQlTester tester, String resourceId, int partNumber) {
        return sign(tester, "part: { resourceId: %s, partNumber: %d }".formatted(resourceId, partNumber));
    }

    private static Map<String, Object> signCompletion(HttpGraphQlTester tester, String resourceId) {
        return sign(tester, "completion: { resourceId: %s }".formatted(resourceId));
    }

    private static Map<String, Object> sign(HttpGraphQlTester tester, String step) {
        return answer(tester, "signVideoUpload", step, "SignVideoUploadResponse { url }");
    }

    private static String signedPart(HttpGraphQlTester tester, String resourceId, int partNumber) {
        return (String) signPart(tester, resourceId, partNumber).get("url");
    }

    private static String signedCompletion(HttpGraphQlTester tester, String resourceId) {
        return (String) signCompletion(tester, resourceId).get("url");
    }

    private static Map<String, Object> remove(HttpGraphQlTester tester, String resourceId) {
        return answer(tester, "deleteResource", "resourceId: " + resourceId, "DeleteResourceResponse { id }");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> videoUpload(HttpGraphQlTester tester, String resourceId) {
        Map<String, Object> data = tester.document(
                        "query { videoUpload(resourceId: %s) { %s } }".formatted(resourceId, UPLOAD_FIELDS))
                .execute()
                .errors()
                .verify()
                .path("")
                .entity(new ParameterizedTypeReference<Map<String, Object>>() {})
                .get();
        return (Map<String, Object>) data.get("videoUpload");
    }

    private int gameMediaRows() {
        Integer count = jdbcTemplate.queryForObject(
                "select count(*) from game_media where game_id = ?", Integer.class, Long.valueOf(gameId));
        return count == null ? 0 : count;
    }

    private String startedGameWithPlayer() {
        String id = createPublicBasketballGameAndGetId(owner);
        String teamId = owner.document("""
                        mutation {
                          addGameParticipant(input: { teamInstance: { requestId: "%s", gameId: %s, name: "Team A" } }) {
                            ... on AddGameParticipantResponse { participant { ... on TeamInstance { id } } }
                          }
                        }
                        """.formatted(UUID.randomUUID(), id))
                .execute()
                .path("addGameParticipant.participant.id")
                .entity(String.class)
                .get();
        assertThat(rows.typename(
                        owner, "addUserToTeamInstance", "teamInstanceId: %s, userId: %d".formatted(teamId, playerId)))
                .isEqualTo("AddUserToTeamInstanceResponse");
        assertThat(rows.typename(owner, "startGame", "id: " + id)).isEqualTo("StartGameResponse");
        return id;
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }
}
