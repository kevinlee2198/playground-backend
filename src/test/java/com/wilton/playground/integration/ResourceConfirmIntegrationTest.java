package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.verify;

import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.service.impl.SniffFixtures;
import com.wilton.playground.resource.service.impl.UploadTargetGuards;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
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
    void avatarReplaceFlow_newestShown_oldDeletedAfterCommit() {
        HttpGraphQlTester user = authenticatedTester("rc-replace");
        provisionUser(user);
        String oldId = fixtures.requestUpload(user, PROFILE_PICTURE, MIME);
        fixtures.typename(user, "confirmUpload", "resourceId: " + oldId);
        String oldKey = fixtures.key(oldId);
        String newId = fixtures.requestUpload(user, PROFILE_PICTURE, MIME);
        fixtures.typename(user, "confirmUpload", "resourceId: " + newId);

        assertThat(fixtures.typename(user, "deleteResource", "resourceId: " + oldId))
                .isEqualTo("DeleteResourceResponse");

        assertThat(currentProfilePictureId(user)).isEqualTo(newId);
        assertThat(jdbcTemplate.queryForObject(
                        "select count(*) from resource_metadata where id = ?", Integer.class, Long.valueOf(oldId)))
                .isZero();
        verify(s3Client).deleteObject(argThat((DeleteObjectRequest r) -> oldKey.equals(r.key())));
    }

    /** D6: a non-uploader's delete of a profile picture is still the Cerbos top-level FORBIDDEN. */
    @Test
    void nonUploader_deleteProfilePicture_staysTopLevelForbidden() {
        HttpGraphQlTester uploader = authenticatedTester("rc-del-uploader");
        HttpGraphQlTester other = authenticatedTester("rc-del-other");
        provisionUser(other);
        String resourceId = fixtures.requestUpload(uploader, PROFILE_PICTURE, MIME);
        fixtures.typename(uploader, "confirmUpload", "resourceId: " + resourceId);

        other.document("""
                        mutation {
                          deleteResource(input: { resourceId: %s }) {
                            ... on DeleteResourceResponse { id }
                          }
                        }
                        """.formatted(resourceId))
                .execute()
                .errors()
                .expect(error -> "FORBIDDEN".equals(error.getExtensions().get("classification")));

        assertThat(fixtures.status(resourceId)).isEqualTo("PERMANENT");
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
