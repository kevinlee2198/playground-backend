package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.wilton.playground.resource.service.impl.SniffFixtures;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/**
 * {@code sendChatMessage} with a media message through the real controller, service transaction and
 * Cerbos: only a CHAT_MEDIA upload requested for the same room is linked, every other resource id is
 * a {@code ResourceNotFoundError} that leaves the row untouched and saves no message, and two concurrent
 * sends of one upload link it exactly once.
 */
class ChatMediaUploadIntegrationTest extends AbstractIntegrationTest {

    private static final String MIME = "image/png";

    @Autowired
    private S3Client s3Client;

    @Autowired
    private S3Presigner s3Presigner;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private UploadTestFixtures fixtures;
    private HttpGraphQlTester sender;
    private HttpGraphQlTester member;
    private String roomA;
    private String roomB;

    @BeforeEach
    void setUp() {
        fixtures = new UploadTestFixtures(s3Client, s3Presigner, jdbcTemplate);
        fixtures.stubPresign();
        fixtures.stubObjectPresent();

        sender = authenticatedTester("cmu-sender");
        member = authenticatedTester("cmu-member");
        provisionUser(sender);
        provisionUser(member);
        Long memberId = getCurrentUserId(member);
        roomA = createGroupChat(sender, "Room A", memberId);
        roomB = createGroupChat(sender, "Room B", memberId);
    }

    @Test
    void memberSendsChatMedia_inRequestedRoom_linksResource() {
        String resourceId = fixtures.requestUpload(member, chatMedia(roomA), MIME);

        String linkedResourceId = member.document("""
                        mutation {
                          sendChatMessage(input: { mediaMessage: { chatRoomId: %s, resourceId: %s } }) {
                            ... on SendChatMessageResponse {
                              chatMessage { ... on MediaChatMessage { resource { id } } }
                            }
                          }
                        }
                        """.formatted(roomA, resourceId))
                .execute()
                .errors()
                .verify()
                .path("sendChatMessage.chatMessage.resource.id")
                .entity(String.class)
                .get();

        assertThat(linkedResourceId).isEqualTo(resourceId);
        assertThat(fixtures.status(resourceId)).isEqualTo("PERMANENT");
        assertThat(fixtures.ownerEntityId(resourceId))
                .isEqualTo(mediaMessageIds(roomA).getFirst());
    }

    @Test
    void uploaderDeleteResource_onOwnSentChatMedia_returnsResourceNotFoundError_messageKeepsResource() {
        String resourceId = fixtures.requestUpload(member, chatMedia(roomA), MIME);
        assertThat(send(member, roomA, resourceId)).isEqualTo("SendChatMessageResponse");

        assertThat(fixtures.typename(member, "deleteResource", "resourceId: " + resourceId))
                .isEqualTo("ResourceNotFoundError");

        assertThat(fixtures.status(resourceId)).isEqualTo("PERMANENT");
        assertThat(mediaMessageIds(roomA)).hasSize(1);
        assertThat(jdbcTemplate.queryForObject(
                        "select count(*) from resource_metadata where id = ?", Integer.class, Long.valueOf(resourceId)))
                .isEqualTo(1);
        verify(s3Client, never()).deleteObject(any(DeleteObjectRequest.class));
    }

    @Test
    void profilePictureResource_viaSendChatMessage_returnsResourceNotFoundError_rowUntouched() {
        String resourceId = fixtures.requestUpload(sender, "userProfilePicture: { placeholder: false }", MIME);

        assertThat(send(sender, roomA, resourceId)).isEqualTo("ResourceNotFoundError");

        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
        assertThat(fixtures.purpose(resourceId)).isEqualTo("USER_PROFILE_PICTURE");
        assertThat(fixtures.ownerEntityId(resourceId)).isEqualTo(getCurrentUserId(sender));
        assertThat(mediaMessageIds(roomA)).isEmpty();
        // S4: before the fix the row became the PERMANENT profile picture of the user whose id equals the
        // new message id. No user may have gained a profile picture.
        assertThat(jdbcTemplate.queryForObject(
                        "select count(*) from resource_metadata where purpose = 'USER_PROFILE_PICTURE'"
                                + " and resource_status = 'PERMANENT'",
                        Long.class))
                .isZero();
    }

    @Test
    void resourceRequestedForRoomA_sentInRoomB_returnsResourceNotFoundError() {
        String resourceId = fixtures.requestUpload(sender, chatMedia(roomA), MIME);

        assertThat(send(sender, roomB, resourceId)).isEqualTo("ResourceNotFoundError");

        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
        assertThat(fixtures.ownerEntityId(resourceId)).isEqualTo(Long.valueOf(roomA));
        assertThat(mediaMessageIds(roomB)).isEmpty();
    }

    @Test
    void resourceNotFoundError_messageCarriesResourceId_notRoomId() {
        String resourceId = fixtures.requestUpload(sender, chatMedia(roomA), MIME);

        String message = sender.document("""
                        mutation {
                          sendChatMessage(input: { mediaMessage: { chatRoomId: %s, resourceId: %s } }) {
                            ... on ResourceNotFoundError { message }
                          }
                        }
                        """.formatted(roomB, resourceId))
                .execute()
                .errors()
                .verify()
                .path("sendChatMessage.message")
                .entity(String.class)
                .get();

        assertThat(message).isEqualTo("resource_metadata not found with id : '%s'".formatted(resourceId));
    }

    @Test
    void gameMediaResource_viaSendChatMessage_returnsResourceNotFoundError() {
        String gameId = createTennisSinglesGameAndGetId(sender);
        String resourceId =
                fixtures.seedPendingUpload("GAME_MEDIA", Long.valueOf(gameId), getCurrentUserId(sender), MIME);

        assertThat(send(sender, roomA, resourceId)).isEqualTo("ResourceNotFoundError");

        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
        assertThat(fixtures.purpose(resourceId)).isEqualTo("GAME_MEDIA");
        assertThat(mediaMessageIds(roomA)).isEmpty();
    }

    @Test
    void memberSendsAnotherMembersPendingUpload_returnsResourceNotFoundError() {
        String resourceId = fixtures.requestUpload(sender, chatMedia(roomA), MIME);

        assertThat(send(member, roomA, resourceId)).isEqualTo("ResourceNotFoundError");

        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
        assertThat(mediaMessageIds(roomA)).isEmpty();
    }

    @Test
    void objectMissing_returnsNotUploaded_noMessage() {
        String resourceId = fixtures.requestUpload(sender, chatMedia(roomA), MIME);
        fixtures.stubObjectMissing();

        assertThat(fixtures.rejectionReason(
                        sender,
                        "sendChatMessage",
                        "mediaMessage: { chatRoomId: %s, resourceId: %s }".formatted(roomA, resourceId)))
                .isEqualTo("NOT_UPLOADED");

        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
        assertThat(mediaMessageIds(roomA)).isEmpty();
    }

    @Test
    void htmlBytes_returnsContentMismatch_noMessage_rowStaysRequested() {
        String resourceId = fixtures.requestUpload(sender, chatMedia(roomA), MIME);
        String key = fixtures.key(resourceId);
        fixtures.stubStoredObject(SniffFixtures.html(), 1024);

        assertThat(fixtures.rejectionReason(
                        sender,
                        "sendChatMessage",
                        "mediaMessage: { chatRoomId: %s, resourceId: %s }".formatted(roomA, resourceId)))
                .isEqualTo("CONTENT_MISMATCH");

        verify(s3Client).deleteObject(argThat((DeleteObjectRequest r) -> key.equals(r.key())));
        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
        assertThat(mediaMessageIds(roomA)).isEmpty();
    }

    @Test
    void concurrentDoubleSend_exactlyOneMessageLinked() throws Exception {
        String resourceId = fixtures.requestUpload(sender, chatMedia(roomA), MIME);

        List<String> typenames;
        try (ExecutorService pool = Executors.newFixedThreadPool(2);
                GameRowLockGate gate = GameRowLockGate.forResourceMetadata(
                        transactionManager, jdbcTemplate, Long.valueOf(resourceId))) {
            gate.hold();
            Future<String> first = pool.submit(() -> send(sender, roomA, resourceId));
            Future<String> second = pool.submit(() -> send(sender, roomA, resourceId));
            gate.awaitWaiters(2);
            gate.release();
            typenames = List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));
        }

        assertThat(typenames).containsExactlyInAnyOrder("SendChatMessageResponse", "ResourceNotFoundError");
        List<Long> messageIds = mediaMessageIds(roomA);
        assertThat(messageIds).hasSize(1);
        assertThat(fixtures.ownerEntityId(resourceId)).isEqualTo(messageIds.getFirst());
        assertThat(fixtures.status(resourceId)).isEqualTo("PERMANENT");
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private String send(HttpGraphQlTester t, String chatRoomId, String resourceId) {
        return fixtures.typename(
                t,
                "sendChatMessage",
                "mediaMessage: { chatRoomId: %s, resourceId: %s }".formatted(chatRoomId, resourceId));
    }

    private List<Long> mediaMessageIds(String chatRoomId) {
        return jdbcTemplate.queryForList(
                "select id from chat_message where room_id = ? and message_type = 'MEDIA'",
                Long.class,
                Long.valueOf(chatRoomId));
    }

    private static String chatMedia(String chatRoomId) {
        return "chatMedia: { chatRoomId: %s }".formatted(chatRoomId);
    }

    private static String createGroupChat(HttpGraphQlTester owner, String name, Long memberId) {
        return owner.document("""
                        mutation {
                          createGroupChat(input: { name: "%s", userIds: [%d] }) {
                            ... on CreateGroupChatResponse { chatRoom { id } }
                          }
                        }
                        """.formatted(name, memberId))
                .execute()
                .path("createGroupChat.chatRoom.id")
                .entity(String.class)
                .get();
    }
}
