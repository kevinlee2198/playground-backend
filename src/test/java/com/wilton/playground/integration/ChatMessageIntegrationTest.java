package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Duration;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;

class ChatMessageIntegrationTest extends AbstractIntegrationTest {

    private static final String USER1_SUB = "chat-msg-user1";
    private static final String USER2_SUB = "chat-msg-user2";

    @Autowired
    private JdbcTemplate jdbcTemplate;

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
        void deleteChatMessage_softDeletes() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_SUB + "-del");
            HttpGraphQlTester user2 = authenticatedTester(USER2_SUB + "-del");
            provisionUser(user2);
            Long user1Id = getCurrentUserId(user1);
            Long user2Id = getCurrentUserId(user2);

            makeMutualFollows(user1, user1Id, user2, user2Id);

            String chatRoomId = createDirectMessageAndGetId(user1, user2Id);
            String messageId = sendTextMessageAndGetId(user1, chatRoomId, "To be deleted");

            user1.document("""
                            mutation {
                              deleteChatMessage(input: { id: %s }) {
                                ... on DeleteChatMessageResponse {
                                  id
                                }
                              }
                            }
                            """.formatted(messageId))
                    .execute()
                    .path("deleteChatMessage.id")
                    .entity(String.class)
                    .isEqualTo(messageId);

            user1.document("""
                            query {
                              chatRoom(id: %s) {
                                chatMessages(last: 10) {
                                  edges {
                                    node {
                                      ... on TextChatMessage {
                                        id
                                        content
                                        deletedDate
                                      }
                                    }
                                  }
                                }
                              }
                            }
                            """.formatted(chatRoomId))
                    .execute()
                    .path("chatRoom.chatMessages.edges[0].node.content")
                    .valueIsNull()
                    .path("chatRoom.chatMessages.edges[0].node.deletedDate")
                    .hasValue();
        }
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
