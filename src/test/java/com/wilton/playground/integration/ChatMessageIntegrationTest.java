package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

class ChatMessageIntegrationTest extends AbstractIntegrationTest {

    private static final String USER1_SUB = "chat-msg-user1";
    private static final String USER2_SUB = "chat-msg-user2";

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private String createDirectMessageAndGetId(HttpGraphQlTester tester, Long otherUserId) {
        return tester.document("""
                        mutation {
                          createDirectMessage(input: { userId: %d }) {
                            ... on CreateDirectMessageResponse {
                              chatRoom { id }
                            }
                          }
                        }
                        """.formatted(otherUserId))
                .execute()
                .path("createDirectMessage.chatRoom.id")
                .entity(String.class)
                .get();
    }

    private String sendTextMessageAndGetId(HttpGraphQlTester tester, String chatRoomId, String content) {
        return tester.document("""
                        mutation {
                          sendChatMessage(input: {
                            textMessage: { chatRoomId: %s, content: "%s" }
                          }) {
                            ... on SendChatMessageResponse {
                              chatMessage {
                                id
                              }
                            }
                          }
                        }
                        """.formatted(chatRoomId, content))
                .execute()
                .path("sendChatMessage.chatMessage.id")
                .entity(String.class)
                .get();
    }

    @Nested
    class MessagePaging {

        @Test
        void lastWithoutBefore_returnsTheNewest_andBeforeWalksBackToTheOldest() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_SUB + "-page");
            HttpGraphQlTester user2 = authenticatedTester(USER2_SUB + "-page");
            provisionUser(user2);
            Long user2Id = getCurrentUserId(user2);
            makeMutualFollows(user1, getCurrentUserId(user1), user2, user2Id);
            String chatRoomId = createDirectMessageAndGetId(user1, user2Id);
            for (String content : List.of("m1", "m2", "m3", "m4", "m5")) {
                sendTextMessageAndGetId(user1, chatRoomId, content);
            }

            GraphQlTester.Response newest = page(user1, chatRoomId, "last: 2");
            assertPage(newest, List.of("m4", "m5"), true, false);

            GraphQlTester.Response middle = page(user1, chatRoomId, beforeStartOf(newest));
            assertThat(contents(middle)).containsExactly("m2", "m3");

            GraphQlTester.Response oldest = page(user1, chatRoomId, beforeStartOf(middle));
            assertThat(contents(oldest)).containsExactly("m1");
            oldest.path("chatRoom.chatMessages.pageInfo.hasPreviousPage")
                    .entity(Boolean.class)
                    .isEqualTo(false);
        }

        @Test
        void lastLargerThanTheList_returnsEverything_withNoPreviousPage() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_SUB + "-page-all");
            HttpGraphQlTester user2 = authenticatedTester(USER2_SUB + "-page-all");
            provisionUser(user2);
            Long user2Id = getCurrentUserId(user2);
            makeMutualFollows(user1, getCurrentUserId(user1), user2, user2Id);
            String chatRoomId = createDirectMessageAndGetId(user1, user2Id);
            sendTextMessageAndGetId(user1, chatRoomId, "m1");
            sendTextMessageAndGetId(user1, chatRoomId, "m2");

            assertPage(page(user1, chatRoomId, "last: 10"), List.of("m1", "m2"), false, false);
        }

        private static void assertPage(
                GraphQlTester.Response page, List<String> expected, boolean hasPreviousPage, boolean hasNextPage) {
            assertThat(contents(page)).isEqualTo(expected);
            page.path("chatRoom.chatMessages.pageInfo.hasPreviousPage")
                    .entity(Boolean.class)
                    .isEqualTo(hasPreviousPage);
            page.path("chatRoom.chatMessages.pageInfo.hasNextPage")
                    .entity(Boolean.class)
                    .isEqualTo(hasNextPage);
        }

        private static String beforeStartOf(GraphQlTester.Response page) {
            return "last: 2, before: \"%s\""
                    .formatted(page.path("chatRoom.chatMessages.pageInfo.startCursor")
                            .entity(String.class)
                            .get());
        }

        private static List<String> contents(GraphQlTester.Response page) {
            return page.path("chatRoom.chatMessages.edges[*].node.content")
                    .entityList(String.class)
                    .get();
        }

        private static GraphQlTester.Response page(HttpGraphQlTester tester, String chatRoomId, String window) {
            GraphQlTester.Response response =
                    tester.document("""
                            query {
                              chatRoom(id: %s) {
                                chatMessages(%s) {
                                  edges { node { ... on TextChatMessage { content } } }
                                  pageInfo { hasNextPage hasPreviousPage startCursor }
                                }
                              }
                            }
                            """.formatted(chatRoomId, window)).execute();
            response.errors().verify();
            return response;
        }
    }

    @Nested
    class SendMessage {

        @Test
        void sendTextMessage_returnsMessage() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_SUB);
            HttpGraphQlTester user2 = authenticatedTester(USER2_SUB);
            provisionUser(user2);
            Long user1Id = getCurrentUserId(user1);
            Long user2Id = getCurrentUserId(user2);

            makeMutualFollows(user1, user1Id, user2, user2Id);

            String chatRoomId = createDirectMessageAndGetId(user1, user2Id);

            user1.document("""
                            mutation {
                              sendChatMessage(input: {
                                textMessage: { chatRoomId: %s, content: "Hello!" }
                              }) {
                                ... on SendChatMessageResponse {
                                  chatMessage {
                                    ... on TextChatMessage {
                                      id
                                      content
                                      user { id }
                                    }
                                  }
                                }
                              }
                            }
                            """.formatted(chatRoomId))
                    .execute()
                    .path("sendChatMessage.chatMessage.content")
                    .entity(String.class)
                    .isEqualTo("Hello!")
                    .path("sendChatMessage.chatMessage.user.id")
                    .entity(String.class)
                    .isEqualTo(String.valueOf(user1Id));
        }

        @Test
        void sendTextMessage_withReply() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_SUB + "-reply");
            HttpGraphQlTester user2 = authenticatedTester(USER2_SUB + "-reply");
            provisionUser(user2);
            Long user1Id = getCurrentUserId(user1);
            Long user2Id = getCurrentUserId(user2);

            makeMutualFollows(user1, user1Id, user2, user2Id);

            String chatRoomId = createDirectMessageAndGetId(user1, user2Id);
            String messageId = sendTextMessageAndGetId(user1, chatRoomId, "Original message");

            user2.document("""
                            mutation {
                              sendChatMessage(input: {
                                textMessage: { chatRoomId: %s, content: "Reply!", replyToId: %s }
                              }) {
                                ... on SendChatMessageResponse {
                                  chatMessage {
                                    ... on TextChatMessage {
                                      content
                                      replyTo {
                                        ... on TextChatMessage {
                                          id
                                          content
                                        }
                                      }
                                    }
                                  }
                                }
                              }
                            }
                            """.formatted(chatRoomId, messageId))
                    .execute()
                    .path("sendChatMessage.chatMessage.content")
                    .entity(String.class)
                    .isEqualTo("Reply!")
                    .path("sendChatMessage.chatMessage.replyTo.id")
                    .entity(String.class)
                    .isEqualTo(messageId);
        }
    }

    @Nested
    class SendMessageToReadOnlyRoom {

        @Test
        void sendChatMessage_readOnlyRoom_returnsChatRoomReadOnlyError() {
            HttpGraphQlTester admin = authenticatedTester(USER1_SUB + "-readonly");
            provisionUser(admin);
            LeagueTestFixtures fixtures = new LeagueTestFixtures(admin);
            String leagueId =
                    fixtures.createLeague(fixtures.createOrganization("Read Only Org"), "Read Only League", "PUBLIC");
            String chatRoomId = admin.document("query { chatRooms(first: 5) { edges { node { id } } } }")
                    .execute()
                    .path("chatRooms.edges[0].node.id")
                    .entity(String.class)
                    .get();
            assertThat(sendTypename(admin, chatRoomId)).isEqualTo("SendChatMessageResponse");

            admin.document("""
                            mutation { archiveLeague(leagueId: "%s") { __typename } }
                            """.formatted(leagueId))
                    .execute()
                    .path("archiveLeague.__typename")
                    .entity(String.class)
                    .isEqualTo("ArchiveLeagueResponse");

            Awaitility.await()
                    .atMost(Duration.ofSeconds(5))
                    .pollInterval(Duration.ofMillis(100))
                    .untilAsserted(() -> assertThat(readOnlyAt(chatRoomId)).isNotNull());
            assertThat(sendTypename(admin, chatRoomId)).isEqualTo("ChatRoomReadOnlyError");
            admin.document("""
                            mutation {
                              sendChatMessage(input: { textMessage: { chatRoomId: %s, content: "late" } }) {
                                ... on ChatRoomReadOnlyError { message chatRoomId }
                              }
                            }
                            """.formatted(chatRoomId))
                    .execute()
                    .path("sendChatMessage.chatRoomId")
                    .entity(String.class)
                    .isEqualTo(chatRoomId);
        }

        private Timestamp readOnlyAt(String chatRoomId) {
            return jdbcTemplate.queryForObject(
                    "SELECT read_only_at FROM chat_room WHERE id = ?", Timestamp.class, Long.parseLong(chatRoomId));
        }

        private String sendTypename(HttpGraphQlTester tester, String chatRoomId) {
            return tester.document("""
                            mutation {
                              sendChatMessage(input: { textMessage: { chatRoomId: %s, content: "hello" } }) {
                                __typename
                              }
                            }
                            """.formatted(chatRoomId))
                    .execute()
                    .path("sendChatMessage.__typename")
                    .entity(String.class)
                    .get();
        }
    }

    @Nested
    class UpdateMessage {

        @Test
        void updateTextMessage_changesContent() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_SUB + "-upd");
            HttpGraphQlTester user2 = authenticatedTester(USER2_SUB + "-upd");
            provisionUser(user2);
            Long user1Id = getCurrentUserId(user1);
            Long user2Id = getCurrentUserId(user2);

            makeMutualFollows(user1, user1Id, user2, user2Id);

            String chatRoomId = createDirectMessageAndGetId(user1, user2Id);
            String messageId = sendTextMessageAndGetId(user1, chatRoomId, "Original");

            user1.document("""
                            mutation {
                              updateChatMessage(input: {
                                textMessage: { id: %s, content: "Updated content" }
                              }) {
                                ... on UpdateChatMessageResponse {
                                  chatMessage {
                                    ... on TextChatMessage {
                                      id
                                      content
                                      updatedDate
                                    }
                                  }
                                }
                              }
                            }
                            """.formatted(messageId))
                    .execute()
                    .path("updateChatMessage.chatMessage.content")
                    .entity(String.class)
                    .isEqualTo("Updated content")
                    .path("updateChatMessage.chatMessage.updatedDate")
                    .hasValue();
        }

        @Test
        void updateTextMessage_carriesTheRoomForAMember_andNoRoomAfterLeaving() {
            HttpGraphQlTester owner = authenticatedTester(USER1_SUB + "-upd-left");
            HttpGraphQlTester leaver = authenticatedTester(USER2_SUB + "-upd-left");
            provisionUser(owner);
            provisionUser(leaver);
            Long leaverId = getCurrentUserId(leaver);
            makeMutualFollows(owner, leaver);
            String chatRoomId = owner.document("""
                            mutation { createGroupChat(input: { name: "Left Behind", userIds: [%d] }) {
                              ... on CreateGroupChatResponse { chatRoom { id } }
                            } }
                            """.formatted(leaverId))
                    .execute()
                    .path("createGroupChat.chatRoom.id")
                    .entity(String.class)
                    .get();
            String messageId = sendTextMessageAndGetId(leaver, chatRoomId, "Before leaving");
            leaver.document("""
                            mutation {
                              updateChatMessage(input: { textMessage: { id: %s, content: "While a member" } }) {
                                ... on UpdateChatMessageResponse {
                                  chatMessage { chatRoom { id } }
                                }
                              }
                            }
                            """.formatted(messageId))
                    .execute()
                    .errors()
                    .verify()
                    .path("updateChatMessage.chatMessage.chatRoom.id")
                    .entity(String.class)
                    .isEqualTo(chatRoomId);
            leaver.document("""
                            mutation { leaveChatRoom(input: { chatRoomId: %s }) { __typename } }
                            """.formatted(chatRoomId))
                    .execute()
                    .path("leaveChatRoom.__typename")
                    .entity(String.class)
                    .isEqualTo("LeaveChatRoomResponse");

            leaver.document("""
                            mutation {
                              updateChatMessage(input: { textMessage: { id: %s, content: "After leaving" } }) {
                                ... on UpdateChatMessageResponse {
                                  chatMessage { id chatRoom { id } }
                                }
                              }
                            }
                            """.formatted(messageId))
                    .execute()
                    .errors()
                    .verify()
                    .path("updateChatMessage.chatMessage.id")
                    .entity(String.class)
                    .isEqualTo(messageId)
                    .path("updateChatMessage.chatMessage.chatRoom")
                    .valueIsNull();
        }
    }

    @Nested
    class DeleteMessage {

        @Test
        void deleteChatMessage_erasesTheText_fromTheListTheReplyAndTheRow() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_SUB + "-del");
            HttpGraphQlTester user2 = authenticatedTester(USER2_SUB + "-del");
            provisionUser(user2);
            Long user1Id = getCurrentUserId(user1);
            Long user2Id = getCurrentUserId(user2);

            makeMutualFollows(user1, user1Id, user2, user2Id);

            String chatRoomId = createDirectMessageAndGetId(user1, user2Id);
            String messageId = sendTextMessageAndGetId(user1, chatRoomId, "To be deleted");
            String replyId = sendReplyAndGetId(user2, chatRoomId, messageId);

            assertThat(deleteTypename(user1, messageId)).isEqualTo("DeleteChatMessageResponse");

            user2.document("""
                            query {
                              chatRoom(id: %s) {
                                chatMessages(last: 10) {
                                  edges {
                                    node {
                                      ... on TextChatMessage {
                                        id
                                        content
                                        deletedDate
                                        replyTo { id deletedDate ... on TextChatMessage { content } }
                                      }
                                    }
                                  }
                                }
                              }
                            }
                            """.formatted(chatRoomId))
                    .execute()
                    .errors()
                    .verify()
                    .path("chatRoom.chatMessages.edges[0].node.id")
                    .entity(String.class)
                    .isEqualTo(messageId)
                    .path("chatRoom.chatMessages.edges[0].node.content")
                    .valueIsNull()
                    .path("chatRoom.chatMessages.edges[0].node.deletedDate")
                    .hasValue()
                    .path("chatRoom.chatMessages.edges[1].node.id")
                    .entity(String.class)
                    .isEqualTo(replyId)
                    .path("chatRoom.chatMessages.edges[1].node.replyTo.id")
                    .entity(String.class)
                    .isEqualTo(messageId)
                    .path("chatRoom.chatMessages.edges[1].node.replyTo.deletedDate")
                    .hasValue()
                    .path("chatRoom.chatMessages.edges[1].node.replyTo.content")
                    .valueIsNull();
            assertThat(storedContent(messageId)).isNull();
        }

        @Test
        void updateChatMessage_afterDelete_returnsMessageNotEditableError_andTheTextStaysErased() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_SUB + "-del-edit");
            HttpGraphQlTester user2 = authenticatedTester(USER2_SUB + "-del-edit");
            String messageId = textMessageInDirectChat(user1, user2);
            assertThat(deleteTypename(user1, messageId)).isEqualTo("DeleteChatMessageResponse");

            assertThat(updateTypename(user1, messageId, "Back again")).isEqualTo("MessageNotEditableError");

            assertThat(storedContent(messageId)).isNull();
            assertThat(storedDeletedDate(messageId)).isNotNull();
        }

        @Test
        void deleteChatMessage_twice_succeedsAndKeepsTheFirstDeletedDate() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_SUB + "-del-twice");
            HttpGraphQlTester user2 = authenticatedTester(USER2_SUB + "-del-twice");
            String messageId = textMessageInDirectChat(user1, user2);
            assertThat(deleteTypename(user1, messageId)).isEqualTo("DeleteChatMessageResponse");
            Timestamp firstDeletedDate = storedDeletedDate(messageId);

            assertThat(deleteTypename(user1, messageId)).isEqualTo("DeleteChatMessageResponse");

            assertThat(storedDeletedDate(messageId)).isEqualTo(firstDeletedDate);
        }
    }

    @Nested
    class EditAgainstDelete {

        private static final String MESSAGE_ROW_LOCK = "id=$1 for no key update";

        @Test
        void deleteQueuedBeforeEdit_refusesTheEdit_andTheMessageStaysErased() throws Exception {
            HttpGraphQlTester user1 = authenticatedTester(USER1_SUB + "-race-de");
            HttpGraphQlTester user2 = authenticatedTester(USER2_SUB + "-race-de");
            String messageId = textMessageInDirectChat(user1, user2);

            List<String> typenames = raceOnTheMessageRow(
                    messageId,
                    () -> deleteTypename(user1, messageId),
                    () -> updateTypename(user1, messageId, "Too late"));

            assertThat(typenames).containsExactly("DeleteChatMessageResponse", "MessageNotEditableError");
            assertThat(storedDeletedDate(messageId)).isNotNull();
            assertThat(storedContent(messageId)).isNull();
        }

        @Test
        void editQueuedBeforeDelete_deleteErasesTheEditedText() throws Exception {
            HttpGraphQlTester user1 = authenticatedTester(USER1_SUB + "-race-ed");
            HttpGraphQlTester user2 = authenticatedTester(USER2_SUB + "-race-ed");
            String messageId = textMessageInDirectChat(user1, user2);

            List<String> typenames = raceOnTheMessageRow(
                    messageId,
                    () -> updateTypename(user1, messageId, "Edited first"),
                    () -> deleteTypename(user1, messageId));

            assertThat(typenames).containsExactly("UpdateChatMessageResponse", "DeleteChatMessageResponse");
            assertThat(storedDeletedDate(messageId)).isNotNull();
            assertThat(storedContent(messageId)).isNull();
        }

        private List<String> raceOnTheMessageRow(String messageId, Callable<String> first, Callable<String> second)
                throws Exception {
            try (ExecutorService pool = Executors.newFixedThreadPool(2);
                    GameRowLockGate gate = GameRowLockGate.holding(
                            transactionManager,
                            jdbcTemplate,
                            "ChatMessage",
                            () -> jdbcTemplate.queryForObject(
                                    "select id from chat_message where id = ? for update",
                                    Long.class,
                                    Long.valueOf(messageId)))) {
                gate.hold();
                Future<String> firstResult = pool.submit(first);
                gate.awaitWaitersOn(MESSAGE_ROW_LOCK, 1);
                Future<String> secondResult = pool.submit(second);
                gate.awaitWaitersOn(MESSAGE_ROW_LOCK, 2);
                gate.release();
                return List.of(firstResult.get(10, TimeUnit.SECONDS), secondResult.get(10, TimeUnit.SECONDS));
            }
        }
    }

    private String textMessageInDirectChat(HttpGraphQlTester user1, HttpGraphQlTester user2) {
        provisionUser(user2);
        Long user1Id = getCurrentUserId(user1);
        Long user2Id = getCurrentUserId(user2);
        makeMutualFollows(user1, user1Id, user2, user2Id);
        String chatRoomId = createDirectMessageAndGetId(user1, user2Id);
        return sendTextMessageAndGetId(user1, chatRoomId, "Original");
    }

    private String sendReplyAndGetId(HttpGraphQlTester tester, String chatRoomId, String replyToId) {
        return tester.document("""
                        mutation {
                          sendChatMessage(input: {
                            textMessage: { chatRoomId: %s, content: "A reply", replyToId: %s }
                          }) {
                            ... on SendChatMessageResponse { chatMessage { id } }
                          }
                        }
                        """.formatted(chatRoomId, replyToId))
                .execute()
                .path("sendChatMessage.chatMessage.id")
                .entity(String.class)
                .get();
    }

    private String deleteTypename(HttpGraphQlTester tester, String messageId) {
        return tester.document("""
                        mutation { deleteChatMessage(input: { id: %s }) { __typename } }
                        """.formatted(messageId))
                .execute()
                .errors()
                .verify()
                .path("deleteChatMessage.__typename")
                .entity(String.class)
                .get();
    }

    private String updateTypename(HttpGraphQlTester tester, String messageId, String content) {
        return tester.document("""
                        mutation {
                          updateChatMessage(input: { textMessage: { id: %s, content: "%s" } }) { __typename }
                        }
                        """.formatted(messageId, content))
                .execute()
                .errors()
                .verify()
                .path("updateChatMessage.__typename")
                .entity(String.class)
                .get();
    }

    private String storedContent(String messageId) {
        return jdbcTemplate.queryForObject(
                "select content from chat_message where id = ?", String.class, Long.valueOf(messageId));
    }

    private Timestamp storedDeletedDate(String messageId) {
        return jdbcTemplate.queryForObject(
                "select deleted_date from chat_message where id = ?", Timestamp.class, Long.valueOf(messageId));
    }

    @Nested
    class ChatMessagesPagination {

        @Test
        void chatMessages_bottomUpPagination() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_SUB + "-page");
            HttpGraphQlTester user2 = authenticatedTester(USER2_SUB + "-page");
            provisionUser(user2);
            Long user1Id = getCurrentUserId(user1);
            Long user2Id = getCurrentUserId(user2);

            makeMutualFollows(user1, user1Id, user2, user2Id);

            String chatRoomId = createDirectMessageAndGetId(user1, user2Id);

            sendTextMessageAndGetId(user1, chatRoomId, "Message 1");
            sendTextMessageAndGetId(user1, chatRoomId, "Message 2");
            sendTextMessageAndGetId(user1, chatRoomId, "Message 3");

            user1.document("""
                            query {
                              chatRoom(id: %s) {
                                chatMessages(first: 2) {
                                  edges {
                                    node {
                                      ... on TextChatMessage {
                                        content
                                      }
                                    }
                                  }
                                  pageInfo {
                                    hasNextPage
                                  }
                                }
                              }
                            }
                            """.formatted(chatRoomId))
                    .execute()
                    .path("chatRoom.chatMessages.edges")
                    .entityList(Object.class)
                    .hasSize(2)
                    .path("chatRoom.chatMessages.pageInfo.hasNextPage")
                    .entity(Boolean.class)
                    .isEqualTo(true);
        }
    }
}
