package com.wilton.playground.integration;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class ChatRoomIntegrationTest extends AbstractIntegrationTest {

    private String createDirectMessageAndGetId(HttpGraphQlTester tester, String otherUserId) {
        return tester.document("""
                        mutation {
                          createDirectMessage(input: { userId: "%s" }) {
                            ... on CreateDirectMessageResponse {
                              chatRoom {
                                id
                              }
                            }
                          }
                        }
                        """.formatted(otherUserId))
                .execute()
                .path("createDirectMessage.chatRoom.id")
                .entity(String.class)
                .get();
    }

    private String createGroupChatAndGetId(HttpGraphQlTester tester, String name, String... memberIds) {
        String userIdsJson = String.join(
                ", ",
                java.util.Arrays.stream(memberIds).map(id -> "\"" + id + "\"").toArray(String[]::new));
        return tester.document("""
                        mutation {
                          createGroupChat(input: { name: "%s", userIds: [%s] }) {
                            ... on CreateGroupChatResponse {
                              chatRoom {
                                id
                              }
                            }
                          }
                        }
                        """.formatted(name, userIdsJson))
                .execute()
                .path("createGroupChat.chatRoom.id")
                .entity(String.class)
                .get();
    }

    @Nested
    class DirectMessage {

        private static final String USER1_ID = "chat-dm-user1";
        private static final String USER2_ID = "chat-dm-user2";

        @Test
        void createDirectMessage_betweenTwoUsers() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_ID);
            HttpGraphQlTester user2 = authenticatedTester(USER2_ID);
            provisionUser(user2);

            makeMutualFollows(user1, USER1_ID, user2, USER2_ID);

            String chatRoomId = createDirectMessageAndGetId(user1, USER2_ID);

            // Query the chat room
            user1.document("""
                            query {
                              chatRoom(id: %s) {
                                __typename
                                id
                                members {
                                  edges {
                                    node {
                                      user { id }
                                      role
                                    }
                                  }
                                }
                              }
                            }
                            """.formatted(chatRoomId))
                    .execute()
                    .path("chatRoom.__typename")
                    .entity(String.class)
                    .isEqualTo("DirectMessageChatRoom")
                    .path("chatRoom.members.edges")
                    .entityList(Object.class)
                    .hasSize(2);
        }

        @Test
        void createDirectMessage_idempotent_returnsSameRoom() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_ID + "-idem");
            HttpGraphQlTester user2 = authenticatedTester(USER2_ID + "-idem");
            provisionUser(user2);

            makeMutualFollows(user1, USER1_ID + "-idem", user2, USER2_ID + "-idem");

            String firstId = createDirectMessageAndGetId(user1, USER2_ID + "-idem");
            String secondId = createDirectMessageAndGetId(user1, USER2_ID + "-idem");

            // Should return the same chat room
            user1.document("""
                            query {
                              chatRoom(id: %s) { id }
                            }
                            """.formatted(firstId))
                    .execute()
                    .path("chatRoom.id")
                    .entity(String.class)
                    .isEqualTo(secondId);
        }

        @Test
        void directMessageChatRoom_query_findsExistingDM() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_ID + "-find");
            HttpGraphQlTester user2 = authenticatedTester(USER2_ID + "-find");
            provisionUser(user2);

            makeMutualFollows(user1, USER1_ID + "-find", user2, USER2_ID + "-find");

            String chatRoomId = createDirectMessageAndGetId(user1, USER2_ID + "-find");

            user1.document("""
                            query {
                              directMessageChatRoom(userId: "%s") {
                                id
                              }
                            }
                            """.formatted(USER2_ID + "-find"))
                    .execute()
                    .path("directMessageChatRoom.id")
                    .entity(String.class)
                    .isEqualTo(chatRoomId);
        }
    }

    @Nested
    class GroupChat {

        private static final String OWNER_ID = "chat-gc-owner";
        private static final String MEMBER1_ID = "chat-gc-member1";
        private static final String MEMBER2_ID = "chat-gc-member2";
        private static final String MEMBER3_ID = "chat-gc-member3";

        @Test
        void createGroupChat_withMembers() {
            HttpGraphQlTester owner = authenticatedTester(OWNER_ID);
            HttpGraphQlTester member1 = authenticatedTester(MEMBER1_ID);
            HttpGraphQlTester member2 = authenticatedTester(MEMBER2_ID);
            provisionUser(member1);
            provisionUser(member2);

            String chatRoomId = createGroupChatAndGetId(owner, "Test Group", MEMBER1_ID, MEMBER2_ID);

            owner.document("""
                            query {
                              chatRoom(id: %s) {
                                __typename
                                ... on GroupChatRoom {
                                  name
                                }
                                members {
                                  edges {
                                    node {
                                      user { id }
                                      role
                                    }
                                  }
                                }
                              }
                            }
                            """.formatted(chatRoomId))
                    .execute()
                    .path("chatRoom.__typename")
                    .entity(String.class)
                    .isEqualTo("GroupChatRoom")
                    .path("chatRoom.name")
                    .entity(String.class)
                    .isEqualTo("Test Group")
                    .path("chatRoom.members.edges")
                    .entityList(Object.class)
                    .hasSize(3);
        }

        @Test
        void addAndRemoveMembers() {
            HttpGraphQlTester owner = authenticatedTester(OWNER_ID + "-ar");
            HttpGraphQlTester member1 = authenticatedTester(MEMBER1_ID + "-ar");
            HttpGraphQlTester member3 = authenticatedTester(MEMBER3_ID + "-ar");
            provisionUser(member1);
            provisionUser(member3);

            // Mutual follow required to add member3 to group chat
            makeMutualFollows(owner, OWNER_ID + "-ar", member3, MEMBER3_ID + "-ar");

            String chatRoomId = createGroupChatAndGetId(owner, "Add/Remove Group", MEMBER1_ID + "-ar");

            // Add member3
            owner.document("""
                            mutation {
                              addChatRoomMember(input: { chatRoomId: %s, userId: "%s" }) {
                                ... on AddChatRoomMemberResponse {
                                  member {
                                    user { id }
                                    role
                                  }
                                }
                              }
                            }
                            """.formatted(chatRoomId, MEMBER3_ID + "-ar"))
                    .execute()
                    .path("addChatRoomMember.member.user.id")
                    .entity(String.class)
                    .isEqualTo(MEMBER3_ID + "-ar")
                    .path("addChatRoomMember.member.role")
                    .entity(String.class)
                    .isEqualTo("MEMBER");

            // Remove member1
            owner.document("""
                            mutation {
                              removeChatRoomMember(input: { chatRoomId: %s, userId: "%s" }) {
                                ... on RemoveChatRoomMemberResponse {
                                  chatRoomId
                                  userId
                                }
                              }
                            }
                            """.formatted(chatRoomId, MEMBER1_ID + "-ar"))
                    .execute()
                    .path("removeChatRoomMember.userId")
                    .entity(String.class)
                    .isEqualTo(MEMBER1_ID + "-ar");
        }

        @Test
        void updateMemberRole_ownerPromotesToAdmin() {
            HttpGraphQlTester owner = authenticatedTester(OWNER_ID + "-role");
            HttpGraphQlTester member1 = authenticatedTester(MEMBER1_ID + "-role");
            provisionUser(member1);

            String chatRoomId = createGroupChatAndGetId(owner, "Role Group", MEMBER1_ID + "-role");

            owner.document("""
                            mutation {
                              updateChatRoomMemberRole(input: {
                                chatRoomId: %s,
                                userId: "%s",
                                role: ADMIN
                              }) {
                                ... on UpdateChatRoomMemberRoleResponse {
                                  member {
                                    user { id }
                                    role
                                  }
                                }
                              }
                            }
                            """.formatted(chatRoomId, MEMBER1_ID + "-role"))
                    .execute()
                    .path("updateChatRoomMemberRole.member.role")
                    .entity(String.class)
                    .isEqualTo("ADMIN");
        }

        @Test
        void ownerCannotLeave_returnsOwnerCannotLeaveError() {
            HttpGraphQlTester owner = authenticatedTester(OWNER_ID + "-leave");
            HttpGraphQlTester member1 = authenticatedTester(MEMBER1_ID + "-leave");
            provisionUser(member1);

            String chatRoomId = createGroupChatAndGetId(owner, "Leave Group", MEMBER1_ID + "-leave");

            owner.document("""
                            mutation {
                              leaveChatRoom(input: { chatRoomId: %s }) {
                                __typename
                                ... on OwnerCannotLeaveError {
                                  message
                                }
                              }
                            }
                            """.formatted(chatRoomId))
                    .execute()
                    .path("leaveChatRoom.__typename")
                    .entity(String.class)
                    .isEqualTo("OwnerCannotLeaveError");
        }

        @Test
        void renameChatRoom_updatesName() {
            HttpGraphQlTester owner = authenticatedTester(OWNER_ID + "-rename");
            HttpGraphQlTester member1 = authenticatedTester(MEMBER1_ID + "-rename");
            provisionUser(member1);

            String chatRoomId = createGroupChatAndGetId(owner, "Original Name", MEMBER1_ID + "-rename");

            owner.document("""
                            mutation {
                              renameChatRoom(input: { chatRoomId: %s, name: "New Name" }) {
                                ... on RenameChatRoomResponse {
                                  chatRoom {
                                    ... on GroupChatRoom {
                                      name
                                    }
                                  }
                                }
                              }
                            }
                            """.formatted(chatRoomId))
                    .execute()
                    .path("renameChatRoom.chatRoom.name")
                    .entity(String.class)
                    .isEqualTo("New Name");
        }
    }
}
