package com.wilton.playground.integration;

import static com.wilton.playground.integration.UploadTestFixtures.REFUSED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.wilton.playground.common.repository.AdvisoryLock;
import com.wilton.playground.resource.domain.FileFormat;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.service.UploadTargetGuard;
import com.wilton.playground.resource.service.impl.SniffFixtures;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectResponse;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

class ResourceConfirmIntegrationTest extends AbstractIntegrationTest {

    private static final String PROFILE_PICTURE = "userProfilePicture: { placeholder: false }";
    private static final String MIME = "image/png";

    @Autowired
    private S3Client s3Client;

    @Autowired
    private S3Presigner s3Presigner;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private List<UploadTargetGuard> uploadTargetGuards;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private AdvisoryLock advisoryLock;

    private UploadTestFixtures fixtures;

    @BeforeEach
    void stubS3() {
        fixtures = new UploadTestFixtures(s3Client, s3Presigner, jdbcTemplate);
        fixtures.stubPresign();
        fixtures.stubObjectPresent();
    }

    @ParameterizedTest
    @EnumSource(UploadPurpose.class)
    void everyPurposeHasAGuardInTheRealContext(UploadPurpose purpose) {
        assertThat(uploadTargetGuards)
                .filteredOn(guard -> guard.purposes().contains(purpose))
                .hasSize(1);
    }

    @Test
    void unknownResourceId_returnsRefusedError_notInternalError() {
        HttpGraphQlTester user = authenticatedTester("rc-unknown");

        assertThat(fixtures.typename(user, "confirmUpload", "resourceId: 999999999"))
                .isEqualTo("RefusedError");
    }

    @Test
    void ownProfilePicture_confirm_returnsConfirmUploadResponse() {
        HttpGraphQlTester user = authenticatedTester("rc-own");
        String resourceId = fixtures.requestUpload(user, PROFILE_PICTURE, MIME);

        assertThat(fixtures.typename(user, "confirmUpload", "resourceId: " + resourceId))
                .isEqualTo("ConfirmUploadResponse");
        assertThat(fixtures.status(resourceId)).isEqualTo("PERMANENT");
    }

    @Test
    void otherUsersPendingProfilePicture_confirm_returnsRefusedError_rowStaysRequested() {
        HttpGraphQlTester uploader = authenticatedTester("rc-uploader");
        HttpGraphQlTester other = authenticatedTester("rc-other");
        provisionUser(other);
        String resourceId = fixtures.requestUpload(uploader, PROFILE_PICTURE, MIME);

        assertThat(fixtures.typename(other, "confirmUpload", "resourceId: " + resourceId))
                .isEqualTo("RefusedError");
        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
    }

    @Test
    void gameMediaResource_onConfirmUpload_returnsRefusedError_rowStaysRequested() {
        HttpGraphQlTester owner = authenticatedTester("rc-game");
        String gameId = createTennisSinglesGameAndGetId(owner);
        String resourceId =
                fixtures.seedPendingUpload("GAME_MEDIA", Long.valueOf(gameId), getCurrentUserId(owner), FileFormat.PNG);

        assertThat(fixtures.typename(owner, "confirmUpload", "resourceId: " + resourceId))
                .isEqualTo("RefusedError");
        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
    }

    @Test
    void chatMediaResource_onConfirmUpload_returnsRefusedError() {
        HttpGraphQlTester owner = authenticatedTester("rc-chat");
        HttpGraphQlTester member = authenticatedTester("rc-chat-member");
        provisionUser(member);
        makeMutualFollows(owner, member);
        String chatRoomId = createGroupChat(owner, getCurrentUserId(member));
        String resourceId = fixtures.requestUpload(owner, "chatMedia: { chatRoomId: %s }".formatted(chatRoomId), MIME);

        assertThat(fixtures.typename(owner, "confirmUpload", "resourceId: " + resourceId))
                .isEqualTo("RefusedError");
        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
    }

    @Test
    void aFileThatNeverArrived_isATopLevelError_andCanBeConfirmedLater() {
        HttpGraphQlTester user = authenticatedTester("rc-retry");
        String resourceId = fixtures.requestUpload(user, PROFILE_PICTURE, MIME);

        fixtures.stubObjectMissing();
        fixtures.assertInternalError(user, "confirmUpload", "resourceId: " + resourceId);
        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");

        fixtures.stubObjectPresent();
        assertThat(fixtures.typename(user, "confirmUpload", "resourceId: " + resourceId))
                .isEqualTo("ConfirmUploadResponse");
        assertThat(fixtures.status(resourceId)).isEqualTo("PERMANENT");
    }

    @Test
    void aFileWithOtherContents_isInput() {
        HttpGraphQlTester user = authenticatedTester("rc-html");
        String resourceId = fixtures.requestUpload(user, PROFILE_PICTURE, MIME);
        String key = UploadTestFixtures.incoming(fixtures.key(resourceId));
        fixtures.stubStoredObject(SniffFixtures.html(), 1024);

        assertThat(confirm(user, resourceId)).isEqualTo("InputError");

        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
        verify(s3Client).deleteObject(argThat((DeleteObjectRequest r) -> key.equals(r.key())));
    }

    @Test
    void pngBytesDeclaredJpeg_isStoredAndReturnedAsPng() {
        HttpGraphQlTester user = authenticatedTester("rc-png-as-jpeg");
        String resourceId = fixtures.requestUpload(user, PROFILE_PICTURE, "image/jpeg");

        assertThat(fixtures.typename(user, "confirmUpload", "resourceId: " + resourceId))
                .isEqualTo("ConfirmUploadResponse");

        assertThat(fixtures.format(resourceId)).isEqualTo("PNG");
    }

    @Test
    void repeatedConfirm_answersWithTheSamePicture() {
        HttpGraphQlTester user = authenticatedTester("rc-twice");
        String resourceId = fixtures.requestUpload(user, PROFILE_PICTURE, MIME);

        Map<String, Object> first = fixtures.confirmedPicture(user, resourceId);
        Map<String, Object> repeat = fixtures.confirmedPicture(user, resourceId);

        assertThat(first).containsEntry("__typename", "ConfirmUploadResponse");
        assertThat(repeat).isEqualTo(first);
        assertThat(permanentProfilePictureIds(getCurrentUserId(user))).containsExactly(resourceId);
        verify(s3Client, times(1)).putObject(any(PutObjectRequest.class), any(Path.class));
        awaitEventPublicationsDrained();
        verify(s3Client, never()).deleteObject(UploadTestFixtures.aStoredFile());
    }

    @Test
    void repeatedConfirm_isOnlyForTheUploader_andOnlyForAPicture() {
        HttpGraphQlTester user = authenticatedTester("rc-twice-own");
        HttpGraphQlTester other = authenticatedTester("rc-twice-other");
        provisionUser(other);
        String resourceId = confirmedProfilePicture(user);

        assertThat(fixtures.confirmedPicture(other, resourceId)).isEqualTo(REFUSED);
        assertThat(fixtures.confirmedGameMedia(user, resourceId)).isEqualTo(REFUSED);
    }

    @Test
    void repeatedConfirm_ofAReplacedPicture_isRefused_theNewOneStays() {
        HttpGraphQlTester user = authenticatedTester("rc-twice-replaced");
        String replaced = confirmedProfilePicture(user);
        String current = confirmedProfilePicture(user);

        assertThat(fixtures.confirmedPicture(user, replaced)).isEqualTo(REFUSED);

        assertThat(currentProfilePictureId(user)).isEqualTo(current);
    }

    @Test
    void repeatedConfirm_ofADeletedPicture_isRefused_andBringsNothingBack() {
        HttpGraphQlTester user = authenticatedTester("rc-twice-deleted");
        String resourceId = confirmedProfilePicture(user);
        assertThat(remove(user, resourceId)).isEqualTo("DeleteResourceResponse");

        assertThat(fixtures.confirmedPicture(user, resourceId)).isEqualTo(REFUSED);

        assertThat(permanentProfilePictureIds(getCurrentUserId(user))).isEmpty();
    }

    @RepeatedTest(5)
    void twoConfirmsOfOnePictureAtOnce_agree_andItIsCurrent() throws Exception {
        HttpGraphQlTester user = authenticatedTester("rc-twice-race");
        String resourceId = fixtures.requestUpload(user, PROFILE_PICTURE, MIME);
        Callable<String> confirm =
                () -> fixtures.confirmedPicture(user, resourceId).toString();

        List<String> answers;
        try (GameRowLockGate gate =
                GameRowLockGate.forResourceMetadata(transactionManager, jdbcTemplate, Long.valueOf(resourceId))) {
            answers = gate.runInQueueOrder(confirm, confirm);
        }

        assertThat(answers).containsOnly(answers.getFirst());
        assertThat(answers.getFirst()).contains("ConfirmUploadResponse");
        assertThat(permanentProfilePictureIds(getCurrentUserId(user))).containsExactly(resourceId);
    }

    @Test
    void aConfirmThatFindsTheSentFileGone_becauseAnotherJustFinished_answersWithTheSamePicture() {
        HttpGraphQlTester user = authenticatedTester("rc-twice-gone");
        String resourceId = fixtures.requestUpload(user, PROFILE_PICTURE, MIME);
        AtomicReference<Map<String, Object>> first = new AtomicReference<>();
        fixtures.beforeTheNextLookAtAFile(() -> {
            first.set(fixtures.confirmedPicture(user, resourceId));
            awaitEventPublicationsDrained();
        });

        Map<String, Object> second = fixtures.confirmedPicture(user, resourceId);

        assertThat(second).containsEntry("__typename", "ConfirmUploadResponse");
        assertThat(second).isEqualTo(first.get());
        assertThat(currentProfilePictureId(user)).isEqualTo(resourceId);
    }

    @Test
    void profilePicture_returnsNewestConfirmed() {
        HttpGraphQlTester user = authenticatedTester("rc-newest");
        provisionUser(user);
        String older = fixtures.requestUpload(user, PROFILE_PICTURE, MIME);
        fixtures.typename(user, "confirmUpload", "resourceId: " + older);
        String newer = fixtures.requestUpload(user, PROFILE_PICTURE, MIME);
        fixtures.typename(user, "confirmUpload", "resourceId: " + newer);

        assertThat(currentProfilePictureId(user)).isEqualTo(newer);
        assertThat(userProfilePictureId(user, getCurrentUserId(user))).isEqualTo(newer);
    }

    @Test
    void avatarReplace_onConfirm_oldRowGone_oldObjectDeletedAfterCommit() {
        HttpGraphQlTester user = authenticatedTester("rc-replace");
        provisionUser(user);
        String oldId = confirmedProfilePicture(user);
        String oldKey = fixtures.key(oldId);
        String newId = fixtures.requestUpload(user, PROFILE_PICTURE, MIME);
        // When S3 is called, read on another thread, hence another connection: it sees the row gone only after commit.
        List<Integer> oldRowsVisibleAtDelete = new CopyOnWriteArrayList<>();
        awaitEventPublicationsDrained();
        doAnswer(invocation -> {
                    if (UploadTestFixtures.removesAStoredFile(invocation.getArgument(0))) {
                        oldRowsVisibleAtDelete.add(CompletableFuture.supplyAsync(() -> rowCount(oldId))
                                .get(5, TimeUnit.SECONDS));
                    }
                    return DeleteObjectResponse.builder().build();
                })
                .when(s3Client)
                .deleteObject(any(DeleteObjectRequest.class));

        assertThat(confirm(user, newId)).isEqualTo("ConfirmUploadResponse");

        assertThat(currentProfilePictureId(user)).isEqualTo(newId);
        assertThat(rowCount(oldId)).isZero();
        awaitEventPublicationsDrained();
        verify(s3Client).deleteObject(argThat((DeleteObjectRequest r) -> oldKey.equals(r.key())));
        assertThat(oldRowsVisibleAtDelete).containsExactly(0);
    }

    @Test
    void concurrentFirstAvatarConfirms_leaveExactlyOnePermanentRow() throws Exception {
        HttpGraphQlTester user = authenticatedTester("rc-race-first");
        provisionUser(user);
        Long userId = getCurrentUserId(user);
        String a = fixtures.requestUpload(user, PROFILE_PICTURE, MIME);
        String b = fixtures.requestUpload(user, PROFILE_PICTURE, MIME);
        Map<String, String> keys = Map.of(a, fixtures.key(a), b, fixtures.key(b));

        List<String> typenames = confirmConcurrently(user, userId, a, b);

        awaitEventPublicationsDrained();
        assertThat(typenames).containsExactly("ConfirmUploadResponse", "ConfirmUploadResponse");
        List<String> permanent = permanentProfilePictureIds(userId);
        assertThat(permanent).hasSize(1).containsAnyOf(a, b);
        String gone = permanent.contains(a) ? b : a;
        verify(s3Client)
                .deleteObject(argThat((DeleteObjectRequest r) -> keys.get(gone).equals(r.key())));
        verify(s3Client, times(1)).deleteObject(UploadTestFixtures.aStoredFile());
    }

    @Test
    void concurrentReplaceConfirms_withExistingAvatar_leaveExactlyOnePermanentRow() throws Exception {
        HttpGraphQlTester user = authenticatedTester("rc-race-replace");
        provisionUser(user);
        Long userId = getCurrentUserId(user);
        String p = confirmedProfilePicture(user);
        String a = fixtures.requestUpload(user, PROFILE_PICTURE, MIME);
        String b = fixtures.requestUpload(user, PROFILE_PICTURE, MIME);
        Map<String, String> keys = Map.of(p, fixtures.key(p), a, fixtures.key(a), b, fixtures.key(b));

        List<String> typenames = confirmConcurrently(user, userId, a, b);

        awaitEventPublicationsDrained();
        assertThat(typenames).containsExactly("ConfirmUploadResponse", "ConfirmUploadResponse");
        List<String> permanent = permanentProfilePictureIds(userId);
        assertThat(permanent).hasSize(1).containsAnyOf(a, b);
        List<String> gone =
                Stream.of(p, a, b).filter(id -> !permanent.contains(id)).toList();
        assertThat(gone).hasSize(2).contains(p);
        for (String id : gone) {
            verify(s3Client, times(1))
                    .deleteObject(
                            argThat((DeleteObjectRequest r) -> keys.get(id).equals(r.key())));
        }
        verify(s3Client, times(2)).deleteObject(UploadTestFixtures.aStoredFile());
    }

    @Test
    void rejectedReplacement_keepsCurrentPicture() {
        HttpGraphQlTester user = authenticatedTester("rc-reject-replace");
        provisionUser(user);
        String current = confirmedProfilePicture(user);
        String currentKey = fixtures.key(current);
        String replacement = fixtures.requestUpload(user, PROFILE_PICTURE, MIME);
        fixtures.stubStoredObject(SniffFixtures.html(), 1024);

        assertThat(confirm(user, replacement)).isEqualTo("InputError");

        assertThat(currentProfilePictureId(user)).isEqualTo(current);
        assertThat(fixtures.status(current)).isEqualTo("PERMANENT");
        assertThat(fixtures.status(replacement)).isEqualTo("REQUESTED");
        awaitEventPublicationsDrained();
        verify(s3Client, never()).deleteObject(argThat((DeleteObjectRequest r) -> currentKey.equals(r.key())));
    }

    @ParameterizedTest
    @ValueSource(strings = {"headObject", "getObjectAsBytes", "getObject", "putObject"})
    void s3FaultWhileVerifying_isTopLevelUnavailable_deletesNothing_rowStaysRequested(String failingCall) {
        HttpGraphQlTester user = authenticatedTester("rc-s3-fault-" + failingCall);
        String resourceId = fixtures.requestUpload(user, PROFILE_PICTURE, MIME);
        S3Exception fault = (S3Exception)
                S3Exception.builder().statusCode(500).message("boom").build();
        switch (failingCall) {
            case "headObject" -> doThrow(fault).when(s3Client).headObject(any(HeadObjectRequest.class));
            case "getObjectAsBytes" -> doThrow(fault).when(s3Client).getObjectAsBytes(any(GetObjectRequest.class));
            case "getObject" -> doThrow(fault).when(s3Client).getObject(any(GetObjectRequest.class), any(Path.class));
            default -> doThrow(fault).when(s3Client).putObject(any(PutObjectRequest.class), any(Path.class));
        }

        user.document("mutation { confirmUpload(input: { resourceId: %s }) { __typename } }".formatted(resourceId))
                .execute()
                .errors()
                .expect(error -> "UNAVAILABLE".equals(String.valueOf(error.getErrorType())))
                .verify();

        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
        awaitEventPublicationsDrained();
        verify(s3Client, never()).deleteObject(any(DeleteObjectRequest.class));
    }

    @Test
    void replace_s3DeleteFails_confirmStillSucceeds() {
        HttpGraphQlTester user = authenticatedTester("rc-replace-s3-down");
        provisionUser(user);
        String oldId = confirmedProfilePicture(user);
        String oldKey = fixtures.key(oldId);
        String newId = fixtures.requestUpload(user, PROFILE_PICTURE, MIME);
        awaitEventPublicationsDrained();
        doThrow(SdkClientException.builder().message("unavailable").build())
                .when(s3Client)
                .deleteObject(any(DeleteObjectRequest.class));

        assertThat(confirm(user, newId)).isEqualTo("ConfirmUploadResponse");

        assertThat(rowCount(oldId)).isZero();
        assertThat(fixtures.status(newId)).isEqualTo("PERMANENT");
        assertThat(currentProfilePictureId(user)).isEqualTo(newId);
        awaitEventPublicationsDrained();
        verify(s3Client).deleteObject(argThat((DeleteObjectRequest r) -> oldKey.equals(r.key())));
    }

    @Test
    void nonOwner_deleteProfilePicture_returnsRefusedError_rowStays() {
        HttpGraphQlTester uploader = authenticatedTester("rc-del-uploader");
        HttpGraphQlTester other = authenticatedTester("rc-del-other");
        provisionUser(other);
        String resourceId = fixtures.requestUpload(uploader, PROFILE_PICTURE, MIME);
        fixtures.typename(uploader, "confirmUpload", "resourceId: " + resourceId);

        String typename = other.document("""
                        mutation {
                          deleteResource(input: { resourceId: %s }) {
                            __typename
                            ... on DeleteResourceResponse { id }
                          }
                        }
                        """.formatted(resourceId))
                .execute()
                .errors()
                .verify()
                .path("deleteResource.__typename")
                .entity(String.class)
                .get();

        assertThat(typename).isEqualTo("RefusedError");
        assertThat(fixtures.status(resourceId)).isEqualTo("PERMANENT");
        awaitEventPublicationsDrained();
        verify(s3Client, never()).deleteObject(UploadTestFixtures.aStoredFile());
    }

    @Test
    void pendingProfilePicture_delete_returnsRefusedError_rowStaysRequested() {
        HttpGraphQlTester user = authenticatedTester("rc-del-pending");
        String resourceId = fixtures.requestUpload(user, PROFILE_PICTURE, MIME);

        assertThat(remove(user, resourceId)).isEqualTo("RefusedError");

        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
        awaitEventPublicationsDrained();
        verify(s3Client, never()).deleteObject(any(DeleteObjectRequest.class));
    }

    @Test
    void replaceQueuedFirst_removeIsRefused_newIsCurrent() throws Exception {
        HttpGraphQlTester user = authenticatedTester("rc-del-replace-first");
        provisionUser(user);
        Long userId = getCurrentUserId(user);
        String p = confirmedProfilePicture(user);
        String pKey = fixtures.key(p);
        String a = fixtures.requestUpload(user, PROFILE_PICTURE, MIME);

        List<String> typenames;
        try (GameRowLockGate gate = profilePictureSlot(userId)) {
            typenames = gate.runInQueueOrder(() -> confirm(user, a), () -> remove(user, p));
        }

        awaitEventPublicationsDrained();
        assertThat(typenames).containsExactly("ConfirmUploadResponse", "RefusedError");
        assertThat(permanentProfilePictureIds(userId)).containsExactly(a);
        verify(s3Client, times(1)).deleteObject(argThat((DeleteObjectRequest r) -> pKey.equals(r.key())));
        verify(s3Client, times(1)).deleteObject(UploadTestFixtures.aStoredFile());
    }

    @Test
    void removeQueuedFirst_removeSucceeds_replaceStillPromotes() throws Exception {
        HttpGraphQlTester user = authenticatedTester("rc-del-remove-first");
        provisionUser(user);
        Long userId = getCurrentUserId(user);
        String p = confirmedProfilePicture(user);
        String pKey = fixtures.key(p);
        String a = fixtures.requestUpload(user, PROFILE_PICTURE, MIME);

        List<String> typenames;
        try (GameRowLockGate gate = profilePictureSlot(userId)) {
            typenames = gate.runInQueueOrder(() -> remove(user, p), () -> confirm(user, a));
        }

        awaitEventPublicationsDrained();
        assertThat(typenames).containsExactly("DeleteResourceResponse", "ConfirmUploadResponse");
        assertThat(permanentProfilePictureIds(userId)).containsExactly(a);
        verify(s3Client, times(1)).deleteObject(argThat((DeleteObjectRequest r) -> pKey.equals(r.key())));
        verify(s3Client, times(1)).deleteObject(UploadTestFixtures.aStoredFile());
    }

    @Test
    void doubleRemove_secondIsRefused_noTopLevelError() throws Exception {
        HttpGraphQlTester user = authenticatedTester("rc-del-double");
        provisionUser(user);
        Long userId = getCurrentUserId(user);
        String p = confirmedProfilePicture(user);
        String pKey = fixtures.key(p);

        List<String> typenames;
        try (GameRowLockGate gate = profilePictureSlot(userId)) {
            typenames = gate.runInQueueOrder(() -> remove(user, p), () -> remove(user, p));
        }

        awaitEventPublicationsDrained();
        assertThat(typenames).containsExactly("DeleteResourceResponse", "RefusedError");
        assertThat(permanentProfilePictureIds(userId)).isEmpty();
        verify(s3Client, times(1)).deleteObject(argThat((DeleteObjectRequest r) -> pKey.equals(r.key())));
        verify(s3Client, times(1)).deleteObject(UploadTestFixtures.aStoredFile());
    }

    private String confirm(HttpGraphQlTester user, String resourceId) {
        return fixtures.typename(user, "confirmUpload", "resourceId: " + resourceId);
    }

    private String remove(HttpGraphQlTester user, String resourceId) {
        return fixtures.typename(user, "deleteResource", "resourceId: " + resourceId);
    }

    private GameRowLockGate profilePictureSlot(Long userId) {
        return GameRowLockGate.forOwnerSlot(
                transactionManager, advisoryLock, jdbcTemplate, UploadPurpose.USER_PROFILE_PICTURE, userId);
    }

    private String confirmedProfilePicture(HttpGraphQlTester user) {
        String resourceId = fixtures.requestUpload(user, PROFILE_PICTURE, MIME);
        assertThat(confirm(user, resourceId)).isEqualTo("ConfirmUploadResponse");
        return resourceId;
    }

    private List<String> confirmConcurrently(HttpGraphQlTester user, Long userId, String first, String second)
            throws Exception {
        try (ExecutorService pool = Executors.newFixedThreadPool(2);
                GameRowLockGate gate = profilePictureSlot(userId)) {
            gate.hold();
            Future<String> firstConfirm = pool.submit(() -> confirm(user, first));
            Future<String> secondConfirm = pool.submit(() -> confirm(user, second));
            gate.awaitWaiters(2);
            gate.release();
            return List.of(firstConfirm.get(10, TimeUnit.SECONDS), secondConfirm.get(10, TimeUnit.SECONDS));
        }
    }

    private List<String> permanentProfilePictureIds(Long userId) {
        return jdbcTemplate.queryForList(
                "select id::text from resource_metadata"
                        + " where purpose = 'USER_PROFILE_PICTURE' and owner_entity_id = ? and resource_status = 'PERMANENT'",
                String.class,
                userId);
    }

    private int rowCount(String resourceId) {
        return jdbcTemplate.queryForObject(
                "select count(*) from resource_metadata where id = ?", Integer.class, Long.valueOf(resourceId));
    }

    private static String currentProfilePictureId(HttpGraphQlTester user) {
        return user.document("query { me { profilePicture { id } } }")
                .execute()
                .path("me.profilePicture.id")
                .entity(String.class)
                .get();
    }

    private static String userProfilePictureId(HttpGraphQlTester viewer, Long userId) {
        return viewer.document("query { user(input: { id: %d }) { profilePicture { id } } }".formatted(userId))
                .execute()
                .path("user.profilePicture.id")
                .entity(String.class)
                .get();
    }

    private static String createGroupChat(HttpGraphQlTester owner, Long memberId) {
        return owner.document("""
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
}
