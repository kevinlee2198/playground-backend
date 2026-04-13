package com.wilton.playground.integration;

import java.util.Arrays;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class ChatRoomIntegrationTest extends AbstractIntegrationTest {

    private String createDirectMessageAndGetId(HttpGraphQlTester tester, Long otherUserId) {
        return tester.document("""
                        mutation {
                          createDirectMessage(input: { userId: %d }) {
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

    private String createGroupChatAndGetId(HttpGraphQlTester tester, String name, Long... memberIds) {
        String userIdsJson = Arrays.stream(memberIds).map(String::valueOf).collect(Collectors.joining(", "));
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

        private static final String USER1_SUB = "chat-dm-user1";
        private static final String USER2_SUB = "chat-dm-user2";

        @Test
        void createDirectMessage_betweenTwoUsers() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_SUB);
            HttpGraphQlTester user2 = authenticatedTester(USER2_SUB);
            provisionUser(user2);
            Long user1Id = getCurrentUserId(user1);
            Long user2Id = getCurrentUserId(user2);

            makeMutualFollows(user1, user1Id, user2, user2Id);

            String chatRoomId = createDirectMessageAndGetId(user1, user2Id);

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
            HttpGraphQlTester user1 = authenticatedTester(USER1_SUB + "-idem");
            HttpGraphQlTester user2 = authenticatedTester(USER2_SUB + "-idem");
            provisionUser(user2);
            Long user1Id = getCurrentUserId(user1);
            Long user2Id = getCurrentUserId(user2);

            makeMutualFollows(user1, user1Id, user2, user2Id);

            String firstId = createDirectMessageAndGetId(user1, user2Id);
            String secondId = createDirectMessageAndGetId(user1, user2Id);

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
            HttpGraphQlTester user1 = authenticatedTester(USER1_SUB + "-find");
            HttpGraphQlTester user2 = authenticatedTester(USER2_SUB + "-find");
            provisionUser(user2);
            Long user1Id = getCurrentUserId(user1);
            Long user2Id = getCurrentUserId(user2);

            makeMutualFollows(user1, user1Id, user2, user2Id);

            String chatRoomId = createDirectMessageAndGetId(user1, user2Id);

            user1.document("""
                            query {
                              directMessageChatRoom(userId: %d) {
                                id
                              }
                            }
                            """.formatted(user2Id))
                    .execute()
                    .path("directMessageChatRoom.id")
                    .entity(String.class)
                    .isEqualTo(chatRoomId);
        }
    }

    @Nested
    class GroupChat {

        private static final String OWNER_SUB = "chat-gc-owner";
        private static final String MEMBER1_SUB = "chat-gc-member1";
        private static final String MEMBER2_SUB = "chat-gc-member2";
        private static final String MEMBER3_SUB = "chat-gc-member3";

        @Test
        void createGroupChat_withMembers() {
            HttpGraphQlTester owner = authenticatedTester(OWNER_SUB);
            HttpGraphQlTester member1 = authenticatedTester(MEMBER1_SUB);
            HttpGraphQlTester member2 = authenticatedTester(MEMBER2_SUB);
            provisionUser(member1);
            provisionUser(member2);
            Long member1Id = getCurrentUserId(member1);
            Long member2Id = getCurrentUserId(member2);

            String chatRoomId = createGroupChatAndGetId(owner, "Test Group", member1Id, member2Id);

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
            HttpGraphQlTester owner = authenticatedTester(OWNER_SUB + "-ar");
            HttpGraphQlTester member1 = authenticatedTester(MEMBER1_SUB + "-ar");
            HttpGraphQlTester member3 = authenticatedTester(MEMBER3_SUB + "-ar");
            provisionUser(member1);
            provisionUser(member3);
            Long ownerId = getCurrentUserId(owner);
            Long member1Id = getCurrentUserId(member1);
            Long member3Id = getCurrentUserId(member3);

            // Mutual follow required to add member3 to group chat
            makeMutualFollows(owner, ownerId, member3, member3Id);

            String chatRoomId = createGroupChatAndGetId(owner, "Add/Remove Group", member1Id);

            // Add member3
            owner.document("""
                            mutation {
                              addChatRoomMember(input: { chatRoomId: %s, userId: %d }) {
                                ... on AddChatRoomMemberResponse {
                                  member {
                                    user { id }
                                    role
                                  }
                                }
                              }
                            }
                            """.formatted(chatRoomId, member3Id))
                    .execute()
                    .path("addChatRoomMember.member.user.id")
                    .entity(String.class)
                    .isEqualTo(String.valueOf(member3Id))
                    .path("addChatRoomMember.member.role")
                    .entity(String.class)
                    .isEqualTo("MEMBER");

            // Remove member1
            owner.document("""
                            mutation {
                              removeChatRoomMember(input: { chatRoomId: %s, userId: %d }) {
                                ... on RemoveChatRoomMemberResponse {
                                  chatRoomId
                                  userId
                                }
                              }
                            }
                            """.formatted(chatRoomId, member1Id))
                    .execute()
                    .path("removeChatRoomMember.userId")
                    .entity(String.class)
                    .isEqualTo(String.valueOf(member1Id));
        }

        @Test
        void updateMemberRole_ownerPromotesToAdmin() {
            HttpGraphQlTester owner = authenticatedTester(OWNER_SUB + "-role");
            HttpGraphQlTester member1 = authenticatedTester(MEMBER1_SUB + "-role");
            provisionUser(member1);
            Long member1Id = getCurrentUserId(member1);

            String chatRoomId = createGroupChatAndGetId(owner, "Role Group", member1Id);

            owner.document("""
                            mutation {
                              updateChatRoomMemberRole(input: {
                                chatRoomId: %s,
                                userId: %d,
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
                            """.formatted(chatRoomId, member1Id))
                    .execute()
                    .path("updateChatRoomMemberRole.member.role")
                    .entity(String.class)
                    .isEqualTo("ADMIN");
        }

        @Test
        void ownerCannotLeave_returnsOwnerCannotLeaveError() {
            HttpGraphQlTester owner = authenticatedTester(OWNER_SUB + "-leave");
            HttpGraphQlTester member1 = authenticatedTester(MEMBER1_SUB + "-leave");
            provisionUser(member1);
            Long member1Id = getCurrentUserId(member1);

            String chatRoomId = createGroupChatAndGetId(owner, "Leave Group", member1Id);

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
            HttpGraphQlTester owner = authenticatedTester(OWNER_SUB + "-rename");
            HttpGraphQlTester member1 = authenticatedTester(MEMBER1_SUB + "-rename");
            provisionUser(member1);
            Long member1Id = getCurrentUserId(member1);

            String chatRoomId = createGroupChatAndGetId(owner, "Original Name", member1Id);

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
