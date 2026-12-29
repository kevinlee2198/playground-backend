package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.integration.ArchiveRaceSupport.Caller;
import com.wilton.playground.notification.service.ChatMessageService;
import com.wilton.playground.resource.domain.FileFormat;
import com.wilton.playground.resource.service.impl.SniffFixtures;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

@ExtendWith(OutputCaptureExtension.class)
class ChatMediaUploadIntegrationTest extends AbstractIntegrationTest {

    private static final String MIME = "image/png";
    private static final String CAPTION = "A private caption";

    @Autowired
    private ChatMessageService chatMessageService;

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
        makeMutualFollows(sender, member);
        roomA = createGroupChat(sender, "Room A", memberId);
        roomB = createGroupChat(sender, "Room B", memberId);
    }

    @Test
    void memberSendsChatMedia_inRequestedRoom_linksResource() {
        String resourceId = fixtures.requestUpload(member, chatMedia(roomA), MIME);

        String linkedResourceId = member.document("""
                        mutation {
                          sendChatMessage(input: { %s }) {
                            ... on SendChatMessageResponse {
                              chatMessage { ... on MediaChatMessage { resource { id } } }
                            }
                          }
                        }
                        """.formatted(mediaMessage(roomA, resourceId, UUID.randomUUID())))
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
    void aVideoSentToAChat_isAnsweredAsAVideoResource() {
        String resourceId = fixtures.requestUpload(member, chatMedia(roomA), "video/webm");
        fixtures.stubStoredObject(SniffFixtures.ebml("webm"), 1024);

        member.document("""
                        mutation {
                          sendChatMessage(input: { %s }) {
                            ... on SendChatMessageResponse {
                              chatMessage { ... on MediaChatMessage { resource { __typename } } }
                            }
                          }
                        }
                        """.formatted(mediaMessage(roomA, resourceId, UUID.randomUUID())))
                .execute()
                .errors()
                .verify()
                .path("sendChatMessage.chatMessage.resource.__typename")
                .entity(String.class)
                .isEqualTo("VideoResource");
    }

    @Test
    void uploaderDeleteResource_onOwnSentChatMedia_isRefused_messageKeepsResource() {
        String resourceId = fixtures.requestUpload(member, chatMedia(roomA), MIME);
        assertThat(send(member, roomA, resourceId)).isEqualTo("SendChatMessageResponse");

        assertThat(fixtures.typename(member, "deleteResource", "resourceId: " + resourceId))
                .isEqualTo("RefusedError");

        assertThat(fixtures.status(resourceId)).isEqualTo("PERMANENT");
        assertThat(mediaMessageIds(roomA)).hasSize(1);
        assertThat(jdbcTemplate.queryForObject(
                        "select count(*) from resource_metadata where id = ?", Integer.class, Long.valueOf(resourceId)))
                .isEqualTo(1);
        awaitEventPublicationsDrained();
        verify(s3Client, never()).deleteObject(UploadTestFixtures.aStoredFile());
    }

    @Test
    void profilePictureResource_viaSendChatMessage_isRefused_rowUntouched() {
        String resourceId = fixtures.requestUpload(sender, "userProfilePicture: { placeholder: false }", MIME);

        assertThat(send(sender, roomA, resourceId)).isEqualTo("RefusedError");

        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
        assertThat(fixtures.purpose(resourceId)).isEqualTo("USER_PROFILE_PICTURE");
        assertThat(fixtures.ownerEntityId(resourceId)).isEqualTo(getCurrentUserId(sender));
        assertThat(mediaMessageIds(roomA)).isEmpty();
        assertThat(jdbcTemplate.queryForObject(
                        "select count(*) from resource_metadata where purpose = 'USER_PROFILE_PICTURE'"
                                + " and resource_status = 'PERMANENT'",
                        Long.class))
                .isZero();
    }

    @Test
    void resourceRequestedForRoomA_sentInRoomB_isRefused() {
        String resourceId = fixtures.requestUpload(sender, chatMedia(roomA), MIME);

        assertThat(send(sender, roomB, resourceId)).isEqualTo("RefusedError");

        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
        assertThat(fixtures.ownerEntityId(resourceId)).isEqualTo(Long.valueOf(roomA));
        assertThat(mediaMessageIds(roomB)).isEmpty();
    }

    @Test
    void gameMediaResource_viaSendChatMessage_isRefused() {
        String gameId = createTennisSinglesGameAndGetId(sender);
        String resourceId = fixtures.seedPendingUpload(
                "GAME_MEDIA", Long.valueOf(gameId), getCurrentUserId(sender), FileFormat.PNG);

        assertThat(send(sender, roomA, resourceId)).isEqualTo("RefusedError");

        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
        assertThat(fixtures.purpose(resourceId)).isEqualTo("GAME_MEDIA");
        assertThat(mediaMessageIds(roomA)).isEmpty();
    }

    @Test
    void memberSendsAnotherMembersPendingUpload_isRefused() {
        String resourceId = fixtures.requestUpload(sender, chatMedia(roomA), MIME);

        assertThat(send(member, roomA, resourceId)).isEqualTo("RefusedError");

        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
        assertThat(mediaMessageIds(roomA)).isEmpty();
    }

    @Test
    void anUploadForADirectChat_isRefusedOnceTheTwoNoLongerFollowEachOther() {
        String direct = sender.document("""
                        mutation {
                          createDirectMessage(input: { userId: %d }) {
                            ... on CreateDirectMessageResponse { chatRoom { id } }
                          }
                        }
                        """.formatted(getCurrentUserId(member)))
                .execute()
                .path("createDirectMessage.chatRoom.id")
                .entity(String.class)
                .get();
        String upload = "mimeType: \"%s\", size: 1024, context: { %s }".formatted(MIME, chatMedia(direct));
        assertThat(fixtures.typename(sender, "requestUpload", upload)).isEqualTo("RequestUploadResponse");

        assertThat(fixtures.typename(member, "unfollowUser", "userId: " + getCurrentUserId(sender)))
                .isEqualTo("UnfollowUserResponse");

        assertThat(fixtures.typename(sender, "requestUpload", upload)).isEqualTo("RefusedError");
    }

    @Test
    void objectMissing_isAnError_noMessage() {
        String resourceId = fixtures.requestUpload(sender, chatMedia(roomA), MIME);
        fixtures.stubObjectMissing();

        fixtures.assertInternalError(sender, "sendChatMessage", mediaMessage(roomA, resourceId, UUID.randomUUID()));

        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
        assertThat(mediaMessageIds(roomA)).isEmpty();
    }

    @Test
    void aFileWithOtherContents_isInput_noMessage_rowStaysRequested() {
        String resourceId = fixtures.requestUpload(sender, chatMedia(roomA), MIME);
        String key = UploadTestFixtures.incoming(fixtures.key(resourceId));
        fixtures.stubStoredObject(SniffFixtures.html(), 1024);

        assertThat(send(sender, roomA, resourceId)).isEqualTo("InputError");

        verify(s3Client).deleteObject(argThat((DeleteObjectRequest r) -> key.equals(r.key())));
        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
        assertThat(mediaMessageIds(roomA)).isEmpty();
    }

    @Test
    void aPhotoSentAgain_answersTheFirstMessage_alsoWithANewUpload() {
        UUID requestId = UUID.randomUUID();
        String resourceId = fixtures.requestUpload(sender, chatMedia(roomA), MIME);
        String newUpload = fixtures.requestUpload(sender, chatMedia(roomA), MIME);

        String first = messageId(send(sender, roomA, resourceId, requestId));
        String again = messageId(send(sender, roomA, resourceId, requestId));
        String withANewUpload = messageId(send(sender, roomA, newUpload, requestId));

        assertThat(List.of(again, withANewUpload)).containsOnly(first);
        assertThat(mediaMessageIds(roomA)).containsExactly(Long.valueOf(first));
        assertThat(fixtures.ownerEntityId(resourceId)).isEqualTo(Long.valueOf(first));
        assertThat(fixtures.status(newUpload)).isEqualTo("REQUESTED");
    }

    @Test
    void aPhotoSentAgain_whileTheFirstIsStillBeingSaved_answersTheFirstMessage() throws Exception {
        UUID requestId = UUID.randomUUID();
        String resourceId = fixtures.requestUpload(sender, chatMedia(roomA), MIME);

        List<String> messages;
        try (ExecutorService pool = Executors.newFixedThreadPool(2);
                GameRowLockGate gate = GameRowLockGate.forResourceMetadata(
                        transactionManager, jdbcTemplate, Long.valueOf(resourceId))) {
            gate.hold();
            Future<String> first = pool.submit(() -> messageId(send(sender, roomA, resourceId, requestId)));
            Future<String> again = pool.submit(() -> messageId(send(sender, roomA, resourceId, requestId)));
            gate.awaitWaiters(2);
            gate.release();
            messages = List.of(first.get(10, TimeUnit.SECONDS), again.get(10, TimeUnit.SECONDS));
        }

        assertThat(messages).containsOnly(messages.getFirst());
        assertThat(mediaMessageIds(roomA)).containsExactly(Long.valueOf(messages.getFirst()));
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

        assertThat(typenames).containsExactlyInAnyOrder("SendChatMessageResponse", "RefusedError");
        List<Long> messageIds = mediaMessageIds(roomA);
        assertThat(messageIds).hasSize(1);
        assertThat(fixtures.ownerEntityId(resourceId)).isEqualTo(messageIds.getFirst());
        assertThat(fixtures.status(resourceId)).isEqualTo("PERMANENT");
    }

    @Test
    void deletedMediaMessage_erasesCaptionAndFile_fromTheListTheReplyAndStorage() {
        String resourceId = fixtures.requestUpload(member, chatMedia(roomA), MIME);
        String key = fixtures.key(resourceId);
        String messageId = sendWithCaption(member, roomA, resourceId);
        String replyId = replyTo(sender, roomA, messageId);

        assertThat(fixtures.typename(member, "deleteChatMessage", "id: " + messageId))
                .isEqualTo("DeleteChatMessageResponse");

        sender.document("""
                        query {
                          chatRoom(id: %s) {
                            chatMessages(last: 10) {
                              edges {
                                node {
                                  ... on UserChatMessage { id deletedDate }
                                  ... on MediaChatMessage { caption resource { id } }
                                  ... on TextChatMessage {
                                    replyTo { id deletedDate ... on MediaChatMessage { caption resource { id } } }
                                  }
                                }
                              }
                            }
                          }
                        }
                        """.formatted(roomA))
                .execute()
                .errors()
                .verify()
                .path("chatRoom.chatMessages.edges[0].node.id")
                .entity(String.class)
                .isEqualTo(messageId)
                .path("chatRoom.chatMessages.edges[0].node.deletedDate")
                .hasValue()
                .path("chatRoom.chatMessages.edges[0].node.caption")
                .valueIsNull()
                .path("chatRoom.chatMessages.edges[0].node.resource")
                .valueIsNull()
                .path("chatRoom.chatMessages.edges[1].node.id")
                .entity(String.class)
                .isEqualTo(replyId)
                .path("chatRoom.chatMessages.edges[1].node.replyTo.id")
                .entity(String.class)
                .isEqualTo(messageId)
                .path("chatRoom.chatMessages.edges[1].node.replyTo.deletedDate")
                .hasValue()
                .path("chatRoom.chatMessages.edges[1].node.replyTo.caption")
                .valueIsNull()
                .path("chatRoom.chatMessages.edges[1].node.replyTo.resource")
                .valueIsNull();

        assertThat(storedCaption(messageId)).isNull();
        assertThat(jdbcTemplate.queryForObject(
                        "select count(*) from resource_metadata where id = ?", Integer.class, Long.valueOf(resourceId)))
                .isZero();
        awaitEventPublicationsDrained();
        verify(s3Client).deleteObject(argThat((DeleteObjectRequest r) -> key.equals(r.key())));
    }

    @Test
    void deleteOfAMediaMessage_rolledBack_keepsTheCaptionTheRowAndTheFile() {
        String resourceId = fixtures.requestUpload(member, chatMedia(roomA), MIME);
        String messageId = sendWithCaption(member, roomA, resourceId);
        PlaygroundPrincipal memberPrincipal =
                ArchiveRaceSupport.principal(new Caller(member, getCurrentUserId(member), "cmu-member"));

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            chatMessageService.deleteMessage(Long.valueOf(messageId), memberPrincipal);
            status.setRollbackOnly();
        });

        assertThat(storedCaption(messageId)).isEqualTo(CAPTION);
        assertThat(fixtures.status(resourceId)).isEqualTo("PERMANENT");
        awaitEventPublicationsDrained();
        verify(s3Client, never()).deleteObject(UploadTestFixtures.aStoredFile());
    }

    @Test
    void mediaMessageWhoseFileIsMissing_isNullWithoutAnError(CapturedOutput output) {
        String messageId = sendWithCaption(member, roomA, fixtures.requestUpload(member, chatMedia(roomA), MIME));
        String missingId = fixtures.requestUpload(member, chatMedia(roomA), MIME);
        String messageWithoutFileId = sendWithCaption(member, roomA, missingId);
        jdbcTemplate.update("delete from resource_metadata where id = ?", Long.valueOf(missingId));

        sender.document("""
                        query {
                          chatRoom(id: %s) {
                            chatMessages(last: 10) {
                              edges { node { ... on MediaChatMessage { id caption deletedDate resource { id } } } }
                            }
                          }
                        }
                        """.formatted(roomA))
                .execute()
                .errors()
                .verify()
                .path("chatRoom.chatMessages.edges[0].node.id")
                .entity(String.class)
                .isEqualTo(messageId)
                .path("chatRoom.chatMessages.edges[0].node.resource")
                .hasValue()
                .path("chatRoom.chatMessages.edges[1].node.id")
                .entity(String.class)
                .isEqualTo(messageWithoutFileId)
                .path("chatRoom.chatMessages.edges[1].node.caption")
                .entity(String.class)
                .isEqualTo(CAPTION)
                .path("chatRoom.chatMessages.edges[1].node.deletedDate")
                .valueIsNull()
                .path("chatRoom.chatMessages.edges[1].node.resource")
                .valueIsNull();
        assertThat(output.getAll().lines().filter(line -> line.contains("The file of chat message")))
                .singleElement()
                .asString()
                .contains(" WARN ")
                .endsWith("The file of chat message " + messageWithoutFileId + " is missing");
    }

    private String sendWithCaption(HttpGraphQlTester t, String chatRoomId, String resourceId) {
        return t.document("""
                        mutation {
                          sendChatMessage(input: {
                            mediaMessage: { requestId: "%s", chatRoomId: %s, resourceId: %s, caption: "%s" }
                          }) {
                            ... on SendChatMessageResponse { chatMessage { id } }
                          }
                        }
                        """.formatted(UUID.randomUUID(), chatRoomId, resourceId, CAPTION))
                .execute()
                .errors()
                .verify()
                .path("sendChatMessage.chatMessage.id")
                .entity(String.class)
                .get();
    }

    private static String replyTo(HttpGraphQlTester t, String chatRoomId, String replyToId) {
        return t.document("""
                        mutation {
                          sendChatMessage(input: {
                            textMessage: { requestId: "%s", chatRoomId: %s, content: "Nice", replyToId: %s }
                          }) {
                            ... on SendChatMessageResponse { chatMessage { id } }
                          }
                        }
                        """.formatted(UUID.randomUUID(), chatRoomId, replyToId))
                .execute()
                .errors()
                .verify()
                .path("sendChatMessage.chatMessage.id")
                .entity(String.class)
                .get();
    }

    private String send(HttpGraphQlTester t, String chatRoomId, String resourceId) {
        return fixtures.typename(t, "sendChatMessage", mediaMessage(chatRoomId, resourceId, UUID.randomUUID()));
    }

    private static GraphQlTester.Response send(
            HttpGraphQlTester t, String chatRoomId, String resourceId, UUID requestId) {
        return t.document("""
                        mutation {
                          sendChatMessage(input: { %s }) {
                            ... on SendChatMessageResponse { chatMessage { id } }
                          }
                        }
                        """.formatted(mediaMessage(chatRoomId, resourceId, requestId)))
                .execute();
    }

    private static String mediaMessage(String chatRoomId, String resourceId, UUID requestId) {
        return "mediaMessage: { requestId: \"%s\", chatRoomId: %s, resourceId: %s }"
                .formatted(requestId, chatRoomId, resourceId);
    }

    private static String messageId(GraphQlTester.Response sent) {
        return sent.path("sendChatMessage.chatMessage.id").entity(String.class).get();
    }

    private String storedCaption(String messageId) {
        return jdbcTemplate.queryForObject(
                "select caption from chat_message where id = ?", String.class, Long.valueOf(messageId));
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
                          createGroupChat(input: { requestId: "%s", name: "%s", userIds: [%d] }) {
                            ... on CreateGroupChatResponse { chatRoom { id } }
                          }
                        }
                        """.formatted(UUID.randomUUID(), name, memberId))
                .execute()
                .path("createGroupChat.chatRoom.id")
                .entity(String.class)
                .get();
    }
}
