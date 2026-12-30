package com.wilton.playground.integration;

import static com.wilton.playground.integration.ArchiveRaceSupport.principal;
import static com.wilton.playground.integration.UploadTestFixtures.REFUSED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.repository.GameMediaRepository;
import com.wilton.playground.core.service.GameMediaService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.integration.ArchiveRaceSupport.Caller;
import com.wilton.playground.resource.domain.FileFormat;
import com.wilton.playground.resource.service.CleanUpload;
import com.wilton.playground.resource.service.ResourceService;
import com.wilton.playground.resource.service.impl.SniffFixtures;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

class GameMediaUploadIntegrationTest extends AbstractIntegrationTest {

    private static final String MIME = "image/png";

    @Autowired
    private S3Client s3Client;

    @Autowired
    private S3Presigner s3Presigner;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private GameService gameService;

    @Autowired
    private GameMediaService gameMediaService;

    @Autowired
    private GameMediaRepository gameMediaRepository;

    @Autowired
    private ResourceService resourceService;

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

    @Test
    void nonParticipant_publicGame_isRefused_noGameMediaRow_resourceStaysRequested() {
        String gameId = startedGameWithPlayer();
        String resourceId = seedGameUpload(stranger, gameId);

        assertThat(confirm(stranger, resourceId)).isEqualTo("RefusedError");

        verify(s3Client, never()).headObject(any(HeadObjectRequest.class));
        assertThat(gameMediaRows(gameId)).isZero();
        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
    }

    @Test
    void playerWhoLeftAfterTheRequest_isRefused_noGameMediaRow_resourceStaysRequested() {
        String gameId = startedGameWithPlayer();
        String resourceId = requestGameUpload(player, gameId);
        Long teamId = rosters.sideOrNull(playerId, Long.valueOf(gameId));
        assertTypename(player, rosters.takeOff(teamId, playerId), RosterMutations.ATHLETES_REMOVED);

        assertThat(confirm(player, resourceId)).isEqualTo("RefusedError");

        verify(s3Client, never()).headObject(any(HeadObjectRequest.class));
        assertThat(gameMediaRows(gameId)).isZero();
        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
    }

    @Test
    void nonUploader_confirmsOthersGameUpload_returnsRefusedError_noRow_staysRequested() {
        String gameId = startedGameWithPlayer();
        String resourceId = requestGameUpload(player, gameId);

        assertThat(fixtures.typename(owner, "confirmGameMediaUpload", "resourceId: %s".formatted(resourceId)))
                .isEqualTo("RefusedError");

        assertThat(gameMediaRows(gameId)).isZero();
        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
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
    void stranger_privateGame_returnsRefusedError() {
        String gameId = createBasketballGame(owner, "PRIVATE");
        startGame(owner, gameId);
        String resourceId = seedGameUpload(stranger, gameId);

        assertThat(confirm(stranger, resourceId)).isEqualTo("RefusedError");
        assertThat(gameMediaRows(gameId)).isZero();
        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
    }

    @Test
    void confirmGameMediaUpload_scheduledGame_thenStarted_retrySucceeds() {
        String gameId = createBasketballGame(owner, "PUBLIC");
        String resourceId = seedGameUpload(owner, gameId);

        assertThat(confirm(owner, resourceId)).isEqualTo("RefusedError");
        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");

        startGame(owner, gameId);
        assertThat(confirm(owner, resourceId)).isEqualTo("ConfirmGameMediaUploadResponse");
        assertThat(fixtures.status(resourceId)).isEqualTo("PERMANENT");
        assertThat(gameMediaRows(gameId)).isEqualTo(1);
    }

    @Test
    void cancelledGame_returnsRefusedError() {
        String gameId = createBasketballGame(owner, "PUBLIC");
        assertTypename(owner, "cancelGame(input: { gameId: %s })".formatted(gameId), "CancelGameResponse");
        String resourceId = seedGameUpload(owner, gameId);

        assertThat(confirm(owner, resourceId)).isEqualTo("RefusedError");
        verify(s3Client, never()).headObject(any(HeadObjectRequest.class));
        assertThat(gameMediaRows(gameId)).isZero();
        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
    }

    @Test
    void confirmGameMediaUpload_gameDeletedAfterRequest_returnsRefusedError() {
        String gameId = createBasketballGame(owner, "PUBLIC");
        String resourceId = seedGameUpload(owner, gameId);
        assertTypename(owner, "deleteGame(input: { id: %s })".formatted(gameId), "DeleteGameResponse");

        assertThat(confirm(owner, resourceId)).isEqualTo("RefusedError");
        assertThat(gameMediaRows(gameId)).isZero();
        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
    }

    @Test
    void profilePictureResource_returnsRefusedError() {
        String resourceId = fixtures.requestUpload(player, "userProfilePicture: { placeholder: false }", MIME);

        assertThat(confirm(player, resourceId)).isEqualTo("RefusedError");
        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
    }

    @Test
    void chatMediaResource_returnsRefusedError() {
        makeMutualFollows(player, owner);
        String roomId = player.document("""
                        mutation {
                          createGroupChat(input: { requestId: "%s", name: "Cross", userIds: [%d] }) {
                            ... on CreateGroupChatResponse { chatRoom { id } }
                          }
                        }
                        """.formatted(UUID.randomUUID(), getCurrentUserId(owner)))
                .execute()
                .path("createGroupChat.chatRoom.id")
                .entity(String.class)
                .get();
        String resourceId = fixtures.requestUpload(player, "chatMedia: { chatRoomId: %s }".formatted(roomId), MIME);

        assertThat(confirm(player, resourceId)).isEqualTo("RefusedError");
        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
        assertThat(fixtures.purpose(resourceId)).isEqualTo("CHAT_MEDIA");
    }

    @Test
    void unknownResourceId_returnsRefusedError() {
        assertThat(confirm(owner, "999999999")).isEqualTo("RefusedError");
    }

    @Test
    void aFileThatNeverArrived_isATopLevelError_rowStaysRequested() {
        String gameId = startedGameWithPlayer();
        String resourceId = requestGameUpload(player, gameId);
        fixtures.stubObjectMissing();

        fixtures.assertInternalError(player, "confirmGameMediaUpload", "resourceId: " + resourceId);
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
        assertThat(fixtures.format(resourceId)).isEqualTo("QUICKTIME");
    }

    @Test
    void videoBytesDeclaredImage_isInput_noGameMedia() {
        String gameId = startedGameWithPlayer();
        String resourceId = requestGameUpload(player, gameId);
        String key = UploadTestFixtures.incoming(fixtures.key(resourceId));
        fixtures.stubStoredObject(SniffFixtures.ftyp("isom", "isom"), 1024);

        assertThat(confirm(player, resourceId)).isEqualTo("InputError");

        verify(s3Client).deleteObject(argThat((DeleteObjectRequest r) -> key.equals(r.key())));
        assertThat(gameMediaRows(gameId)).isZero();
        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
    }

    @Test
    void repeatedConfirm_answersWithTheSameMedia_theGameHasItOnce() {
        String gameId = startedGameWithPlayer();
        String resourceId = requestGameUpload(player, gameId);

        Map<String, Object> first = fixtures.confirmedGameMedia(player, resourceId);
        Map<String, Object> repeat = fixtures.confirmedGameMedia(player, resourceId);

        assertThat(first).containsEntry("__typename", "ConfirmGameMediaUploadResponse");
        assertThat(repeat).isEqualTo(first);
        assertThat(gameMediaRows(gameId)).isEqualTo(1);
        verify(s3Client, times(1)).putObject(any(PutObjectRequest.class), any(Path.class));
    }

    @Test
    void repeatedConfirm_isOnlyForTheUploader_andOnlyForGameMedia() {
        String gameId = startedGameWithPlayer();
        String resourceId = requestGameUpload(player, gameId);
        assertThat(confirm(player, resourceId)).isEqualTo("ConfirmGameMediaUploadResponse");

        assertThat(fixtures.confirmedGameMedia(owner, resourceId)).isEqualTo(REFUSED);
        assertThat(fixtures.confirmedGameMedia(stranger, resourceId)).isEqualTo(REFUSED);
        assertThat(fixtures.confirmedPicture(player, resourceId)).isEqualTo(REFUSED);
        assertThat(gameMediaRows(gameId)).isEqualTo(1);
    }

    @Test
    void repeatedConfirm_afterTheMediaWasDeleted_isRefused_andBringsNothingBack() {
        String gameId = startedGameWithPlayer();
        String resourceId = requestGameUpload(player, gameId);
        assertThat(confirm(player, resourceId)).isEqualTo("ConfirmGameMediaUploadResponse");
        assertThat(deleteGameMedia(owner, gameMediaId(gameId))).isEqualTo("DeleteGameMediaResponse");

        assertThat(fixtures.confirmedGameMedia(player, resourceId)).isEqualTo(REFUSED);
        assertThat(gameMediaRows(gameId)).isZero();
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "updateGame(input: { id: %1$s, visibility: PUBLIC }) | UpdateGameResponse | true",
                "updateGame(input: { id: %1$s, visibility: PRIVATE }) | UpdateGameResponse | false",
                "blockUser(input: { userId: %2$d }) | BlockUserResponse | true",
                "deleteGame(input: { id: %1$s }) | DeleteGameResponse | false"
            })
    void repeatedConfirm_byAPlayerWhoLeft_showsExactlyWhatTheirGamePageShows(
            String changeByTheOwner, String changed, boolean shown) {
        String gameId = startedGameWithPlayer();
        String resourceId = requestGameUpload(player, gameId);
        Map<String, Object> first = fixtures.confirmedGameMedia(player, resourceId);
        String mediaId = gameMediaId(gameId);
        Long teamId = rosters.sideOrNull(playerId, Long.valueOf(gameId));
        assertTypename(player, rosters.takeOff(teamId, playerId), RosterMutations.ATHLETES_REMOVED);
        assertTypename(owner, changeByTheOwner.formatted(gameId, playerId), changed);

        Map<String, Object> repeat = fixtures.confirmedGameMedia(player, resourceId);

        assertThat(mediaIdsOnTheGamePage(player, gameId)).isEqualTo(shown ? List.of(mediaId) : List.of());
        assertThat(repeat).isEqualTo(shown ? first : REFUSED);
    }

    @RepeatedTest(5)
    void twoConfirmsAtOnce_makeOneMedia_andAgree() throws Exception {
        String gameId = startedGameWithPlayer();
        String resourceId = requestGameUpload(player, gameId);
        Callable<String> confirm =
                () -> fixtures.confirmedGameMedia(player, resourceId).toString();

        List<String> answers;
        try (GameRowLockGate gate =
                GameRowLockGate.forResourceMetadata(transactionManager, jdbcTemplate, Long.valueOf(resourceId))) {
            answers = gate.runInQueueOrder(confirm, confirm);
        }

        assertThat(answers).containsOnly(answers.getFirst());
        assertThat(answers.getFirst()).contains("ConfirmGameMediaUploadResponse");
        assertThat(gameMediaRows(gameId)).isEqualTo(1);
    }

    @Test
    void aConfirmThatFindsTheSentFileGone_becauseAnotherJustFinished_answersWithTheSameMedia() {
        String gameId = startedGameWithPlayer();
        String resourceId = requestGameUpload(player, gameId);
        AtomicReference<Map<String, Object>> first = new AtomicReference<>();
        fixtures.beforeTheNextLookAtAFile(() -> {
            first.set(fixtures.confirmedGameMedia(player, resourceId));
            awaitEventPublicationsDrained();
        });

        Map<String, Object> second = fixtures.confirmedGameMedia(player, resourceId);

        assertThat(second).containsEntry("__typename", "ConfirmGameMediaUploadResponse");
        assertThat(second).isEqualTo(first.get());
        assertThat(gameMediaRows(gameId)).isEqualTo(1);
    }

    @Test
    void ownerDeletesParticipantsUploadedMedia_rowAndObjectRemoved() {
        String gameId = startedGameWithPlayer();
        String resourceId = requestGameUpload(player, gameId);
        assertThat(confirm(player, resourceId)).isEqualTo("ConfirmGameMediaUploadResponse");
        String key = fixtures.key(resourceId);

        assertThat(deleteGameMedia(owner, gameMediaId(gameId))).isEqualTo("DeleteGameMediaResponse");

        assertThat(gameMediaRows(gameId)).isZero();
        assertThat(resourceRows(resourceId)).isZero();
        awaitEventPublicationsDrained();
        verify(s3Client).deleteObject(argThat((DeleteObjectRequest r) -> key.equals(r.key())));
    }

    @Test
    void uploaderDeleteResource_onOwnConfirmedGameMedia_returnsRefusedError_mediaIntact() {
        String gameId = startedGameWithPlayer();
        String resourceId = requestGameUpload(player, gameId);
        assertThat(confirm(player, resourceId)).isEqualTo("ConfirmGameMediaUploadResponse");

        assertThat(fixtures.typename(player, "deleteResource", "resourceId: " + resourceId))
                .isEqualTo("RefusedError");

        assertThat(gameMediaRows(gameId)).isEqualTo(1);
        assertThat(resourceRows(resourceId)).isEqualTo(1);
    }

    @Test
    void deleteGameMedia_s3DeleteFails_stillReturnsResponse() {
        String gameId = startedGameWithPlayer();
        String resourceId = requestGameUpload(player, gameId);
        assertThat(confirm(player, resourceId)).isEqualTo("ConfirmGameMediaUploadResponse");
        awaitEventPublicationsDrained();
        doThrow(SdkClientException.create("down")).when(s3Client).deleteObject(any(DeleteObjectRequest.class));

        assertThat(deleteGameMedia(owner, gameMediaId(gameId))).isEqualTo("DeleteGameMediaResponse");

        assertThat(gameMediaRows(gameId)).isZero();
        assertThat(resourceRows(resourceId)).isZero();
    }

    @Test
    void deletingAGame_removesTheFilesOfItsPhotoAndItsVideo() {
        String gameId = startedGameWithPlayer();
        String photo = confirmedPhoto(gameId);
        String video = confirmedVideo(gameId);
        String photoOfAnotherGame = confirmedPhoto(startedGameWithPlayer());
        String keptKey = fixtures.key(photoOfAnotherGame);
        awaitEventPublicationsDrained();
        assertThat(fixtures.storedKeys()).containsExactlyInAnyOrder(fixtures.key(photo), fixtures.key(video), keptKey);

        deleteGame(gameId);

        assertThat(resourceRows(photo)).isZero();
        assertThat(resourceRows(video)).isZero();
        assertThat(resourceRows(photoOfAnotherGame)).isEqualTo(1);
        awaitEventPublicationsDrained();
        assertThat(fixtures.storedKeys()).containsExactly(keptKey);
    }

    @Test
    void deletingAGame_whileStorageIsDown_succeeds_andTheFileIsStillToBeRemoved() {
        String gameId = startedGameWithPlayer();
        confirmedPhoto(gameId);
        awaitEventPublicationsDrained();
        doThrow(SdkClientException.create("down")).when(s3Client).deleteObject(any(DeleteObjectRequest.class));

        deleteGame(gameId);

        awaitEventPublicationsDrained();
        assertThat(jdbcTemplate.queryForList("select status from event_publication", String.class))
                .containsExactly("FAILED");
    }

    @Test
    void deletingAGame_thatIsRolledBack_keepsItsFiles() {
        String gameId = startedGameWithPlayer();
        String photo = confirmedPhoto(gameId);
        awaitEventPublicationsDrained();
        PlaygroundPrincipal ownerPrincipal = principal(new Caller(owner, getCurrentUserId(owner), "gmu-owner"));

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            gameService.deleteGame(Long.valueOf(gameId), ownerPrincipal);
            status.setRollbackOnly();
        });

        awaitEventPublicationsDrained();
        assertThat(gameMediaRows(gameId)).isEqualTo(1);
        assertThat(fixtures.status(photo)).isEqualTo("PERMANENT");
        assertThat(fixtures.storedKeys()).containsExactly(fixtures.key(photo));
    }

    @Test
    void deletingAGame_whileAPhotoIsBeingAdded_removesThatFileToo() throws Exception {
        String gameId = startedGameWithPlayer();
        String photo = requestGameUpload(player, gameId);
        PlaygroundPrincipal playerPrincipal = principal(new Caller(player, playerId, "gmu-player"));
        CleanUpload upload = resourceService.cleanUpload(Long.valueOf(photo), playerPrincipal);

        try (ExecutorService pool = Executors.newSingleThreadExecutor();
                GameRowLockGate gate =
                        GameRowLockGate.holding(transactionManager, jdbcTemplate, "photo being added", () -> {
                            gameMediaService.confirmUploadedMedia(upload, playerPrincipal);
                            gameMediaRepository.flush();
                        })) {
            gate.hold();
            Future<?> deletion = pool.submit(() -> deleteGame(gameId));
            gate.awaitWaiterOn("delete from game");
            gate.release();
            deletion.get(10, TimeUnit.SECONDS);
        }

        awaitEventPublicationsDrained();
        assertThat(resourceRows(photo)).isZero();
        assertThat(fixtures.storedKeys()).isEmpty();
    }

    private String confirmedPhoto(String gameId) {
        fixtures.stubObjectPresent();
        String resourceId = requestGameUpload(player, gameId);
        assertThat(confirm(player, resourceId)).isEqualTo("ConfirmGameMediaUploadResponse");
        return resourceId;
    }

    private String confirmedVideo(String gameId) {
        fixtures.stubStoredObject(SniffFixtures.ftyp("isom", "isom"), 1024);
        String resourceId = fixtures.requestUpload(player, "gameMedia: { gameId: %s }".formatted(gameId), "video/mp4");
        assertThat(confirm(player, resourceId)).isEqualTo("ConfirmGameMediaUploadResponse");
        return resourceId;
    }

    private void deleteGame(String gameId) {
        assertTypename(owner, "deleteGame(input: { id: %s })".formatted(gameId), "DeleteGameResponse");
    }

    private String confirm(HttpGraphQlTester tester, String resourceId) {
        return fixtures.typename(tester, "confirmGameMediaUpload", "resourceId: " + resourceId);
    }

    private String requestGameUpload(HttpGraphQlTester tester, String gameId) {
        return fixtures.requestUpload(tester, "gameMedia: { gameId: %s }".formatted(gameId), MIME);
    }

    private String seedGameUpload(HttpGraphQlTester uploader, String gameId) {
        return fixtures.seedPendingUpload(
                "GAME_MEDIA", Long.valueOf(gameId), getCurrentUserId(uploader), FileFormat.PNG);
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

    private static List<String> mediaIdsOnTheGamePage(HttpGraphQlTester tester, String gameId) {
        return tester.document(
                        "query { game(id: %s) { media(first: 10) { edges { node { id } } } } }".formatted(gameId))
                .execute()
                .errors()
                .satisfy(_ -> {})
                .path("$..id")
                .entityList(String.class)
                .get();
    }

    private String startedGameWithPlayer() {
        String gameId = createBasketballGame(owner, "PUBLIC");
        RosterMutations.sideFrom(owner, RosterMutations.addSide(gameId, "Team A", playerId));
        startGame(owner, gameId);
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
