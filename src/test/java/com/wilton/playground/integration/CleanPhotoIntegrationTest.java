package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.wilton.playground.resource.domain.FileFormat;
import com.wilton.playground.resource.service.impl.PhotoFixtures;
import com.wilton.playground.resource.service.impl.PhotoJudge;
import com.wilton.playground.resource.service.impl.SniffFixtures;
import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import software.amazon.awssdk.core.exception.ApiCallTimeoutException;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

@ExtendWith(OutputCaptureExtension.class)
class CleanPhotoIntegrationTest extends AbstractIntegrationTest {

    private static final int TURNED = 6;
    private static final int KIB = 1024;

    enum Way {
        PROFILE_PICTURE,
        GAME_MEDIA,
        CHAT
    }

    @Autowired
    private S3Client s3Client;

    @Autowired
    private S3Presigner s3Presigner;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private UploadTestFixtures uploads;
    private HttpGraphQlTester uploader;
    private HttpGraphQlTester other;
    private Long uploaderId;
    private String gameId;
    private String roomId;
    private List<Path> temporaryFilesBefore;

    @BeforeEach
    void setUp() throws IOException {
        uploads = new UploadTestFixtures(s3Client, s3Presigner, jdbcTemplate);
        uploads.stubPresign();
        uploader = authenticatedTester("cp-uploader");
        other = authenticatedTester("cp-other");
        uploaderId = getCurrentUserId(uploader);
        makeMutualFollows(uploader, other);
        gameId = createTennisSinglesGameAndGetId(uploader);
        assertThat(uploads.typename(uploader, "startGame", "id: " + gameId)).isEqualTo("StartGameResponse");
        roomId = createGroupChat();
        temporaryFilesBefore = temporaryFiles();
    }

    @ParameterizedTest
    @EnumSource(Way.class)
    void aPhoto_tellsNobodyWhereWhenOrWithWhatItWasTaken(Way way, CapturedOutput log) throws IOException {
        byte[] sent = PhotoFixtures.asSent(FileFormat.JPEG, TURNED);
        assertThat(PhotoJudge.read(sent).hasPosition()).isTrue();
        uploads.stubArrivingFile(sent);
        String resourceId = uploads.requestUpload(uploader, context(way), "image/jpeg", sent.length);
        String key = uploads.key(resourceId);

        assertThat(confirm(way, resourceId)).isEqualTo(confirmed(way));

        for (HttpGraphQlTester viewer : List.of(other, uploader)) {
            String link = link(way, viewer);
            assertThat(link).contains(key).doesNotContain("incoming").doesNotContain("Reef");
            PhotoJudge opened = PhotoJudge.read(uploads.open(link));
            assertThat(opened.hasPosition()).isFalse();
            assertThat(opened.hasPreview()).isFalse();
            assertThat(opened.words()).doesNotContain(PhotoFixtures.WORDS);
            assertThat(opened.turning()).isEqualTo(TURNED);
            assertThat(opened.hasColourProfile()).isTrue();
            assertThat(storedSize(resourceId)).isEqualTo(uploads.open(link).length);
        }
        assertThat(uploads.callsInsideATransaction()).isEmpty();
        awaitEventPublicationsDrained();
        assertThat(uploads.storedKeys()).containsExactly(key);
        assertThat(log.getAll()).doesNotContain(PhotoFixtures.WORDS).doesNotContain(key);
        assertThat(temporaryFiles()).isEqualTo(temporaryFilesBefore);
    }

    @ParameterizedTest
    @EnumSource(Way.class)
    void aPhotoThatCannotBeCleaned_isRefused_shownToNobody_andGone(Way way, CapturedOutput log) throws IOException {
        uploads.stubObjectPresent();
        String current = uploads.requestUpload(uploader, context(Way.PROFILE_PICTURE), "image/png");
        assertThat(confirm(Way.PROFILE_PICTURE, current)).isEqualTo(confirmed(Way.PROFILE_PICTURE));
        awaitEventPublicationsDrained();
        uploads.stubStoredObject(PhotoFixtures.concat(SniffFixtures.png(), PhotoFixtures.words()), KIB);
        String resourceId = uploads.requestUpload(uploader, context(way), "image/png");

        assertThat(confirm(way, resourceId)).isEqualTo("InputError");

        assertThat(uploads.status(resourceId)).isEqualTo("REQUESTED");
        assertThat(uploads.storedKeys()).containsExactly(uploads.key(current));
        assertThat(link(Way.PROFILE_PICTURE, other)).contains(uploads.key(current));
        assertThat(shownInGame()).isEmpty();
        assertThat(shownInChat()).isEmpty();
        assertThat(log.getAll().lines().filter(line -> line.contains("upload_rejected")))
                .singleElement()
                .asString()
                .contains("reason=CANNOT_BE_CLEANED declared=PNG detected=PNG");
        assertThat(log.getAll()).doesNotContain(PhotoFixtures.WORDS).doesNotContain(uploads.key(resourceId));
        assertThat(temporaryFiles()).isEqualTo(temporaryFilesBefore);
    }

    @ParameterizedTest
    @EnumSource(Way.class)
    void storageThatDoesNotTakeTheCleanPhoto_isTryAgain_andTryingAgainWorks(Way way) throws IOException {
        uploads.stubObjectPresent();
        String resourceId = uploads.requestUpload(uploader, context(way), "image/png");
        String key = uploads.key(resourceId);
        doThrow(ApiCallTimeoutException.create(8000))
                .when(s3Client)
                .putObject(any(PutObjectRequest.class), any(Path.class));

        confirmation(way, resourceId)
                .errors()
                .satisfy(errors -> assertThat(errors)
                        .singleElement()
                        .satisfies(error -> assertThat(error.getErrorType()).hasToString("UNAVAILABLE")));
        assertThat(uploads.status(resourceId)).isEqualTo("REQUESTED");
        assertThat(temporaryFiles()).isEqualTo(temporaryFilesBefore);

        uploads.stubStoring();
        assertThat(confirm(way, resourceId)).isEqualTo(confirmed(way));
        assertThat(uploads.open(link(way, other))).isEqualTo(PhotoFixtures.plain(FileFormat.PNG));
        awaitEventPublicationsDrained();
        assertThat(uploads.storedKeys()).containsExactly(key);
    }

    @Test
    void aVideo_isStoredAsItWasSent_withoutPassingThroughTheServer() {
        byte[] sent = PhotoFixtures.concat(SniffFixtures.ftyp("isom", "isom"), PhotoFixtures.words());
        uploads.stubArrivingFile(sent);
        String resourceId = uploads.requestUpload(uploader, context(Way.GAME_MEDIA), "video/mp4", sent.length);
        String key = uploads.key(resourceId);

        assertThat(confirm(Way.GAME_MEDIA, resourceId)).isEqualTo(confirmed(Way.GAME_MEDIA));

        assertThat(uploads.open(link(Way.GAME_MEDIA, other))).isEqualTo(sent);
        awaitEventPublicationsDrained();
        assertThat(uploads.storedKeys()).containsExactly(key);
        assertThat(uploads.callsInsideATransaction()).isEmpty();
        verify(s3Client, never()).getObject(any(GetObjectRequest.class), any(Path.class));
    }

    @ParameterizedTest
    @CsvSource({"true, image/png, photo.png", "false, image/png, photo.png", "true, video/mp4, video.mp4"})
    void aFile_isCalledByItsKind_neverByTheNameItHadOnThePhone(boolean nameSent, String type, String shownName) {
        if (type.startsWith("video")) {
            uploads.stubStoredObject(SniffFixtures.ftyp("isom", "isom"), KIB);
        } else {
            uploads.stubObjectPresent();
        }
        String resourceId = nameSent
                ? uploads.requestUpload(uploader, context(Way.CHAT), type)
                : uploads.requestUploadWithoutAName(uploader, context(Way.CHAT), type);
        assertThat(confirm(Way.CHAT, resourceId)).isEqualTo(confirmed(Way.CHAT));

        assertThat(strings(
                        other,
                        "chatRoom(id: %s) { chatMessages(last: 10) { edges { node { ... on MediaChatMessage { resource { filename } } } } } }"
                                .formatted(roomId),
                        "$..filename"))
                .containsExactly(shownName);
        String link = URLDecoder.decode(link(Way.CHAT, other), StandardCharsets.UTF_8);
        assertThat(link).endsWith("inline; filename=\"" + shownName + "\"");
        assertThat(jdbcTemplate.queryForObject(
                        "select to_jsonb(r)::text from resource_metadata r where id = ?",
                        String.class,
                        Long.valueOf(resourceId)))
                .contains(uploads.key(resourceId))
                .doesNotContain("Reef");
    }

    @Test
    void aPhotoMessageSentAgain_isNotCleanedAgain() {
        uploads.stubObjectPresent();
        String resourceId = uploads.requestUpload(uploader, context(Way.CHAT), "image/png");
        String again = uploads.requestUpload(uploader, context(Way.CHAT), "image/png");
        UUID requestId = UUID.randomUUID();

        assertThat(send(resourceId, requestId)).isEqualTo(confirmed(Way.CHAT));
        assertThat(send(again, requestId)).isEqualTo(confirmed(Way.CHAT));

        assertThat(shownInChat()).hasSize(1);
        verify(s3Client, times(1)).putObject(any(PutObjectRequest.class), any(Path.class));
    }

    @Test
    void aPhotoWhoseConfirmIsRefusedAgainAndAgain_isTransferredOnce() {
        uploads.stubObjectPresent();
        String resourceId = uploads.requestUpload(uploader, context(Way.GAME_MEDIA), "image/png");

        assertThat(confirm(Way.PROFILE_PICTURE, resourceId)).isEqualTo("RefusedError");
        assertThat(confirm(Way.PROFILE_PICTURE, resourceId)).isEqualTo("RefusedError");
        assertThat(confirm(Way.GAME_MEDIA, resourceId)).isEqualTo(confirmed(Way.GAME_MEDIA));

        verify(s3Client, times(1)).putObject(any(PutObjectRequest.class), any(Path.class));
        assertThat(uploads.open(link(Way.GAME_MEDIA, other))).isEqualTo(PhotoFixtures.plain(FileFormat.PNG));
        assertThat(storedSize(resourceId)).isEqualTo(PhotoFixtures.plain(FileFormat.PNG).length);
    }

    private String context(Way way) {
        return switch (way) {
            case PROFILE_PICTURE -> "userProfilePicture: { placeholder: false }";
            case GAME_MEDIA -> "gameMedia: { gameId: %s }".formatted(gameId);
            case CHAT -> "chatMedia: { chatRoomId: %s }".formatted(roomId);
        };
    }

    private GraphQlTester.Response confirmation(Way way, String resourceId) {
        return uploader.document("mutation { %s(input: { %s }) { __typename } }"
                        .formatted(field(way), input(way, resourceId, UUID.randomUUID())))
                .execute();
    }

    private String confirm(Way way, String resourceId) {
        return uploads.typename(uploader, field(way), input(way, resourceId, UUID.randomUUID()));
    }

    private String send(String resourceId, UUID requestId) {
        return uploads.typename(uploader, field(Way.CHAT), input(Way.CHAT, resourceId, requestId));
    }

    private static String field(Way way) {
        return switch (way) {
            case PROFILE_PICTURE -> "confirmUpload";
            case GAME_MEDIA -> "confirmGameMediaUpload";
            case CHAT -> "sendChatMessage";
        };
    }

    private String input(Way way, String resourceId, UUID requestId) {
        return switch (way) {
            case PROFILE_PICTURE, GAME_MEDIA -> "resourceId: " + resourceId;
            case CHAT ->
                "mediaMessage: { requestId: \"%s\", chatRoomId: %s, resourceId: %s }"
                        .formatted(requestId, roomId, resourceId);
        };
    }

    private static String confirmed(Way way) {
        return switch (way) {
            case PROFILE_PICTURE -> "ConfirmUploadResponse";
            case GAME_MEDIA -> "ConfirmGameMediaUploadResponse";
            case CHAT -> "SendChatMessageResponse";
        };
    }

    private String link(Way way, HttpGraphQlTester viewer) {
        return switch (way) {
            case PROFILE_PICTURE ->
                strings(
                                viewer,
                                "user(input: { id: %d }) { profilePicture { downloadUrl } }".formatted(uploaderId),
                                "$..downloadUrl")
                        .getFirst();
            case GAME_MEDIA -> gameLinks(viewer).getFirst();
            case CHAT -> chatLinks(viewer).getFirst();
        };
    }

    private List<String> shownInGame() {
        return gameLinks(other);
    }

    private List<String> shownInChat() {
        return chatLinks(other);
    }

    private List<String> gameLinks(HttpGraphQlTester viewer) {
        return strings(
                viewer, "game(id: %s) { media(first: 10) { edges { node { url } } } }".formatted(gameId), "$..url");
    }

    private List<String> chatLinks(HttpGraphQlTester viewer) {
        return strings(
                viewer,
                "chatRoom(id: %s) { chatMessages(last: 10) { edges { node { ... on MediaChatMessage { resource { downloadUrl } } } } } }"
                        .formatted(roomId),
                "$..downloadUrl");
    }

    private static List<String> strings(HttpGraphQlTester viewer, String query, String path) {
        return viewer.document("query { " + query + " }")
                .execute()
                .errors()
                .verify()
                .path(path)
                .entityList(String.class)
                .get();
    }

    private long storedSize(String resourceId) {
        return jdbcTemplate.queryForObject(
                "select size from resource_metadata where id = ?", Long.class, Long.valueOf(resourceId));
    }

    private String createGroupChat() {
        return uploader.document("""
                        mutation {
                          createGroupChat(input: { requestId: "%s", name: "Photos", userIds: [%d] }) {
                            ... on CreateGroupChatResponse { chatRoom { id } }
                          }
                        }
                        """.formatted(UUID.randomUUID(), getCurrentUserId(other)))
                .execute()
                .path("createGroupChat.chatRoom.id")
                .entity(String.class)
                .get();
    }

    private static List<Path> temporaryFiles() throws IOException {
        try (Stream<Path> files = Files.list(Path.of(System.getProperty("java.io.tmpdir")))) {
            return files.filter(file -> file.getFileName().toString().startsWith("photo"))
                    .sorted()
                    .toList();
        }
    }
}
