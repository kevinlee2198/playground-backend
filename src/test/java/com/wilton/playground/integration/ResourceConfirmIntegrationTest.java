package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.repository.ResourceMetadataRepository;
import com.wilton.playground.resource.service.impl.SniffFixtures;
import com.wilton.playground.resource.service.impl.UploadTargetGuards;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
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
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/**
 * Generic {@code confirmUpload} through the real controller, service transaction and Cerbos: typed
 * errors reach the caller (no controller transaction to turn them into INTERNAL_ERROR), and only
 * the caller's own profile-picture uploads are accepted.
 */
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
    private UploadTargetGuards uploadTargetGuards;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private ResourceMetadataRepository resourceMetadataRepository;

    private UploadTestFixtures fixtures;

    @BeforeEach
    void stubS3() {
        fixtures = new UploadTestFixtures(s3Client, s3Presigner, jdbcTemplate);
        fixtures.stubPresign();
        fixtures.stubObjectPresent();
    }

    @ParameterizedTest
    @EnumSource(
            value = UploadPurpose.class,
            names = {"USER_PROFILE_PICTURE", "GAME_MEDIA", "CHAT_MEDIA"})
    void everyNonLogoPurposeHasAGuardInTheRealContext(UploadPurpose purpose) {
        assertThat(uploadTargetGuards.forPurpose(purpose).purposes()).contains(purpose);
    }

    @Test
    void unknownResourceId_returnsResourceNotFoundError_notInternalError() {
        HttpGraphQlTester user = authenticatedTester("rc-unknown");

        assertThat(fixtures.typename(user, "confirmUpload", "resourceId: 999999999"))
                .isEqualTo("ResourceNotFoundError");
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
    void otherUsersPendingProfilePicture_confirm_returnsResourceNotFoundError_rowStaysRequested() {
        HttpGraphQlTester uploader = authenticatedTester("rc-uploader");
        HttpGraphQlTester other = authenticatedTester("rc-other");
        provisionUser(other);
        String resourceId = fixtures.requestUpload(uploader, PROFILE_PICTURE, MIME);

        assertThat(fixtures.typename(other, "confirmUpload", "resourceId: " + resourceId))
                .isEqualTo("ResourceNotFoundError");
        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
    }

    @Test
    void otherUsersPendingProfilePicture_confirm_getsSameMessageAsUnknownId() {
        HttpGraphQlTester uploader = authenticatedTester("rc-msg-uploader");
        HttpGraphQlTester other = authenticatedTester("rc-msg-other");
        provisionUser(other);
        String resourceId = fixtures.requestUpload(uploader, PROFILE_PICTURE, MIME);
        String unknownId = "999999999";

        String otherMessage = fixtures.errorMessage(other, "confirmUpload", "resourceId: " + resourceId);
        String unknownMessage = fixtures.errorMessage(other, "confirmUpload", "resourceId: " + unknownId);

        assertThat(otherMessage.replace(resourceId, "<id>")).isEqualTo(unknownMessage.replace(unknownId, "<id>"));
        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
    }

    @Test
    void gameMediaResource_onConfirmUpload_returnsResourceNotFoundError_rowStaysRequested() {
        HttpGraphQlTester owner = authenticatedTester("rc-game");
        String gameId = createTennisSinglesGameAndGetId(owner);
        String resourceId =
                fixtures.seedPendingUpload("GAME_MEDIA", Long.valueOf(gameId), getCurrentUserId(owner), MIME);

        assertThat(fixtures.typename(owner, "confirmUpload", "resourceId: " + resourceId))
                .isEqualTo("ResourceNotFoundError");
        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
    }

    @Test
    void chatMediaResource_onConfirmUpload_returnsResourceNotFoundError() {
        HttpGraphQlTester owner = authenticatedTester("rc-chat");
        HttpGraphQlTester member = authenticatedTester("rc-chat-member");
        provisionUser(member);
        String chatRoomId = createGroupChat(owner, getCurrentUserId(member));
        String resourceId = fixtures.requestUpload(owner, "chatMedia: { chatRoomId: %s }".formatted(chatRoomId), MIME);

        assertThat(fixtures.typename(owner, "confirmUpload", "resourceId: " + resourceId))
                .isEqualTo("ResourceNotFoundError");
        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
    }

    @Test
    void confirmUpload_objectMissing_thenUploaded_retrySucceeds() {
        HttpGraphQlTester user = authenticatedTester("rc-retry");
        String resourceId = fixtures.requestUpload(user, PROFILE_PICTURE, MIME);

        fixtures.stubObjectMissing();
        assertThat(fixtures.rejectionReason(user, "confirmUpload", "resourceId: " + resourceId))
                .isEqualTo("NOT_UPLOADED");
        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");

        fixtures.stubObjectPresent();
        assertThat(fixtures.typename(user, "confirmUpload", "resourceId: " + resourceId))
                .isEqualTo("ConfirmUploadResponse");
        assertThat(fixtures.status(resourceId)).isEqualTo("PERMANENT");
    }

    @Test
    void htmlBytes_onProfilePicture_returnsContentMismatch_deletesObject_rowStaysRequested() {
        HttpGraphQlTester user = authenticatedTester("rc-html");
        String resourceId = fixtures.requestUpload(user, PROFILE_PICTURE, MIME);
        String key = fixtures.key(resourceId);
        fixtures.stubStoredObject(SniffFixtures.html(), 1024);

        assertThat(fixtures.rejectionReason(user, "confirmUpload", "resourceId: " + resourceId))
                .isEqualTo("CONTENT_MISMATCH");

        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
        verify(s3Client).deleteObject(argThat((DeleteObjectRequest r) -> key.equals(r.key())));
    }

    @Test
    void pngBytesDeclaredJpeg_isStoredAndReturnedAsPng() {
        HttpGraphQlTester user = authenticatedTester("rc-png-as-jpeg");
        String resourceId = fixtures.requestUpload(user, PROFILE_PICTURE, "image/jpeg");

        assertThat(fixtures.typename(user, "confirmUpload", "resourceId: " + resourceId))
                .isEqualTo("ConfirmUploadResponse");

        assertThat(jdbcTemplate.queryForObject(
                        "select mime_type from resource_metadata where id = ?", String.class, Long.valueOf(resourceId)))
                .isEqualTo("image/png");
        assertThat(jdbcTemplate.queryForObject(
                        "select filename from resource_metadata where id = ?", String.class, Long.valueOf(resourceId)))
                .isEqualTo("f.png");
    }

    @Test
    void confirmUpload_twice_secondReturnsResourceNotFoundError() {
        HttpGraphQlTester user = authenticatedTester("rc-twice");
        String resourceId = fixtures.requestUpload(user, PROFILE_PICTURE, MIME);

        assertThat(fixtures.typename(user, "confirmUpload", "resourceId: " + resourceId))
                .isEqualTo("ConfirmUploadResponse");
        assertThat(fixtures.typename(user, "confirmUpload", "resourceId: " + resourceId))
                .isEqualTo("ResourceNotFoundError");
        assertThat(fixtures.status(resourceId)).isEqualTo("PERMANENT");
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
        doAnswer(invocation -> {
                    oldRowsVisibleAtDelete.add(
                            CompletableFuture.supplyAsync(() -> rowCount(oldId)).get(5, TimeUnit.SECONDS));
                    return DeleteObjectResponse.builder().build();
                })
                .when(s3Client)
                .deleteObject(any(DeleteObjectRequest.class));

        assertThat(confirm(user, newId)).isEqualTo("ConfirmUploadResponse");

        assertThat(currentProfilePictureId(user)).isEqualTo(newId);
        assertThat(rowCount(oldId)).isZero();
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

        assertThat(typenames).containsExactly("ConfirmUploadResponse", "ConfirmUploadResponse");
        List<String> permanent = permanentProfilePictureIds(userId);
        assertThat(permanent).hasSize(1).containsAnyOf(a, b);
        String gone = permanent.contains(a) ? b : a;
        verify(s3Client)
                .deleteObject(argThat((DeleteObjectRequest r) -> keys.get(gone).equals(r.key())));
        verify(s3Client, times(1)).deleteObject(any(DeleteObjectRequest.class));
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

        // Which confirm commits first is not deterministic, so assert on whichever rows are gone.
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
        verify(s3Client, times(2)).deleteObject(any(DeleteObjectRequest.class));
    }

    @Test
    void rejectedReplacement_keepsCurrentPicture() {
        HttpGraphQlTester user = authenticatedTester("rc-reject-replace");
        provisionUser(user);
        String current = confirmedProfilePicture(user);
        String currentKey = fixtures.key(current);
        String replacement = fixtures.requestUpload(user, PROFILE_PICTURE, MIME);
        fixtures.stubStoredObject(SniffFixtures.html(), 1024);

        assertThat(fixtures.rejectionReason(user, "confirmUpload", "resourceId: " + replacement))
                .isEqualTo("CONTENT_MISMATCH");

        assertThat(currentProfilePictureId(user)).isEqualTo(current);
        assertThat(fixtures.status(current)).isEqualTo("PERMANENT");
        assertThat(fixtures.status(replacement)).isEqualTo("REQUESTED");
        verify(s3Client, never()).deleteObject(argThat((DeleteObjectRequest r) -> currentKey.equals(r.key())));
    }

    /** D5: an S3 fault while verifying is a top-level INTERNAL_ERROR, never a rejection, and deletes nothing. */
    @ParameterizedTest
    @ValueSource(strings = {"headObject", "getObjectAsBytes"})
    void s3FaultWhileVerifying_isTopLevelInternalError_deletesNothing_rowStaysRequested(String failingCall) {
        HttpGraphQlTester user = authenticatedTester("rc-s3-fault-" + failingCall);
        String resourceId = fixtures.requestUpload(user, PROFILE_PICTURE, MIME);
        S3Exception fault = (S3Exception)
                S3Exception.builder().statusCode(500).message("boom").build();
        if ("headObject".equals(failingCall)) {
            doThrow(fault).when(s3Client).headObject(any(HeadObjectRequest.class));
        } else {
            doThrow(fault).when(s3Client).getObjectAsBytes(any(GetObjectRequest.class));
        }

        user.document("mutation { confirmUpload(input: { resourceId: %s }) { __typename } }".formatted(resourceId))
                .execute()
                .errors()
                .expect(error -> "INTERNAL_ERROR".equals(String.valueOf(error.getErrorType())))
                .verify();

        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
        verify(s3Client, never()).deleteObject(any(DeleteObjectRequest.class));
    }

    @Test
    void replace_s3DeleteFails_confirmStillSucceeds() {
        HttpGraphQlTester user = authenticatedTester("rc-replace-s3-down");
        provisionUser(user);
        String oldId = confirmedProfilePicture(user);
        String oldKey = fixtures.key(oldId);
        String newId = fixtures.requestUpload(user, PROFILE_PICTURE, MIME);
        doThrow(SdkClientException.builder().message("unavailable").build())
                .when(s3Client)
                .deleteObject(any(DeleteObjectRequest.class));

        assertThat(confirm(user, newId)).isEqualTo("ConfirmUploadResponse");

        assertThat(rowCount(oldId)).isZero();
        assertThat(fixtures.status(newId)).isEqualTo("PERMANENT");
        assertThat(currentProfilePictureId(user)).isEqualTo(newId);
        verify(s3Client).deleteObject(argThat((DeleteObjectRequest r) -> oldKey.equals(r.key())));
    }

    /** D7: a profile picture is readable by anyone, so a stranger's delete is a refusal, not a top-level error. */
    @Test
    void nonOwner_deleteProfilePicture_returnsUploadNotPermittedError_rowStays() {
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

        assertThat(typename).isEqualTo("UploadNotPermittedError");
        assertThat(fixtures.status(resourceId)).isEqualTo("PERMANENT");
        verify(s3Client, never()).deleteObject(any(DeleteObjectRequest.class));
    }

    /** D8: an unconfirmed upload cannot be deleted; it expires on its own. */
    @Test
    void pendingProfilePicture_delete_returnsResourceNotFoundError_rowStaysRequested() {
        HttpGraphQlTester user = authenticatedTester("rc-del-pending");
        String resourceId = fixtures.requestUpload(user, PROFILE_PICTURE, MIME);

        assertThat(remove(user, resourceId)).isEqualTo("ResourceNotFoundError");

        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
        verify(s3Client, never()).deleteObject(any(DeleteObjectRequest.class));
    }

    /**
     * D8, replace queued first: the remove's re-check after the slot sees the committed replace. This is the order
     * that tells {@code existsById} from {@code findById}: the cached row would flush a 0-row DELETE.
     */
    @Test
    void replaceQueuedFirst_removeIsResourceNotFound_newIsCurrent() throws Exception {
        HttpGraphQlTester user = authenticatedTester("rc-del-replace-first");
        provisionUser(user);
        Long userId = getCurrentUserId(user);
        String p = confirmedProfilePicture(user);
        String pKey = fixtures.key(p);
        String a = fixtures.requestUpload(user, PROFILE_PICTURE, MIME);

        List<String> typenames;
        try (GameRowLockGate gate = profilePictureSlot(userId)) {
            typenames = submitInQueueOrder(gate, () -> confirm(user, a), () -> remove(user, p));
        }

        assertThat(typenames).containsExactly("ConfirmUploadResponse", "ResourceNotFoundError");
        assertThat(permanentProfilePictureIds(userId)).containsExactly(a);
        verify(s3Client, times(1)).deleteObject(argThat((DeleteObjectRequest r) -> pKey.equals(r.key())));
        verify(s3Client, times(1)).deleteObject(any(DeleteObjectRequest.class));
    }

    /** D8, remove queued first: the replace then finds no current file and simply promotes. */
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
            typenames = submitInQueueOrder(gate, () -> remove(user, p), () -> confirm(user, a));
        }

        assertThat(typenames).containsExactly("DeleteResourceResponse", "ConfirmUploadResponse");
        assertThat(permanentProfilePictureIds(userId)).containsExactly(a);
        verify(s3Client, times(1)).deleteObject(argThat((DeleteObjectRequest r) -> pKey.equals(r.key())));
        verify(s3Client, times(1)).deleteObject(any(DeleteObjectRequest.class));
    }

    /** D8: two removes of one file serialize on the slot; the second sees the row gone. */
    @Test
    void doubleRemove_secondIsResourceNotFound_noTopLevelError() throws Exception {
        HttpGraphQlTester user = authenticatedTester("rc-del-double");
        provisionUser(user);
        Long userId = getCurrentUserId(user);
        String p = confirmedProfilePicture(user);
        String pKey = fixtures.key(p);

        List<String> typenames;
        try (GameRowLockGate gate = profilePictureSlot(userId)) {
            typenames = submitInQueueOrder(gate, () -> remove(user, p), () -> remove(user, p));
        }

        assertThat(typenames).containsExactly("DeleteResourceResponse", "ResourceNotFoundError");
        assertThat(permanentProfilePictureIds(userId)).isEmpty();
        verify(s3Client, times(1)).deleteObject(argThat((DeleteObjectRequest r) -> pKey.equals(r.key())));
        verify(s3Client, times(1)).deleteObject(any(DeleteObjectRequest.class));
    }

    private String confirm(HttpGraphQlTester user, String resourceId) {
        return fixtures.typename(user, "confirmUpload", "resourceId: " + resourceId);
    }

    private String remove(HttpGraphQlTester user, String resourceId) {
        return fixtures.typename(user, "deleteResource", "resourceId: " + resourceId);
    }

    private GameRowLockGate profilePictureSlot(Long userId) {
        return GameRowLockGate.forOwnerSlot(
                transactionManager,
                resourceMetadataRepository,
                jdbcTemplate,
                UploadPurpose.USER_PROFILE_PICTURE,
                userId);
    }

    /**
     * Queues {@code first}, then {@code second}, behind the held lock, so each acquires it in that order, then lets
     * them run. Each callable fails on a top-level error. Returns their {@code __typename}s in submission order.
     */
    private List<String> submitInQueueOrder(GameRowLockGate gate, Callable<String> first, Callable<String> second)
            throws Exception {
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<String> firstResult;
            Future<String> secondResult;
            // Release before the pool closes: closing waits for the queued requests, which wait on the gate.
            try {
                gate.hold();
                firstResult = pool.submit(first);
                gate.awaitWaiters(1);
                secondResult = pool.submit(second);
                gate.awaitWaiters(2);
            } finally {
                gate.release();
            }
            return List.of(firstResult.get(10, TimeUnit.SECONDS), secondResult.get(10, TimeUnit.SECONDS));
        }
    }

    private String confirmedProfilePicture(HttpGraphQlTester user) {
        String resourceId = fixtures.requestUpload(user, PROFILE_PICTURE, MIME);
        assertThat(confirm(user, resourceId)).isEqualTo("ConfirmUploadResponse");
        return resourceId;
    }

    /**
     * Confirms {@code first} and {@code second} at once while the owner's slot is held, so both have locked their
     * own pending row and wait on the slot, then lets them run.
     */
    private List<String> confirmConcurrently(HttpGraphQlTester user, Long userId, String first, String second)
            throws Exception {
        try (ExecutorService pool = Executors.newFixedThreadPool(2);
                GameRowLockGate gate = GameRowLockGate.forOwnerSlot(
                        transactionManager,
                        resourceMetadataRepository,
                        jdbcTemplate,
                        UploadPurpose.USER_PROFILE_PICTURE,
                        userId)) {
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
}
