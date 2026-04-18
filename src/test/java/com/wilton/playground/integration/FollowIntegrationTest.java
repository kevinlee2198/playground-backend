package com.wilton.playground.integration;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class FollowIntegrationTest extends AbstractIntegrationTest {

    private void unfollowUser(HttpGraphQlTester tester, Long targetUserId) {
        tester.document("""
                        mutation {
                          unfollowUser(input: { userId: %d }) {
                            ... on UnfollowUserResponse {
                              user { id }
                              wasMutualFollow
                            }
                          }
                        }
                        """.formatted(targetUserId))
                .execute()
                .path("unfollowUser.user.id")
                .hasValue();
    }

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

    private void makeMutualFollow(
            HttpGraphQlTester follower, Long followingId, HttpGraphQlTester following, Long followerId) {
        followUser(follower, followingId);
        followUser(following, followerId);
    }

    private void addIndividualParticipant(HttpGraphQlTester tester, String gameId, String userId) {
        tester.document("""
                        mutation {
                          addGameParticipant(input: {
                            individual: { gameId: %s, userId: %s }
                          }) {
                            ... on AddGameParticipantResponse {
                              participant { id }
                            }
                          }
                        }
                        """.formatted(gameId, userId))
                .execute()
                .path("addGameParticipant")
                .hasValue();
    }

    @Nested
    class FollowLifecycle {

        private static final String USER1_SUB = "follow-lc-user1";
        private static final String USER2_SUB = "follow-lc-user2";

        @Test
        void follow_queriesFollowersAndFollowing_thenUnfollow() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_SUB);
            HttpGraphQlTester user2 = authenticatedTester(USER2_SUB);
            provisionUser(user2);
            Long user1Id = getCurrentUserId(user1);
            Long user2Id = getCurrentUserId(user2);

            // user1 follows user2
            followUser(user1, user2Id);

            // user2 should appear in user1's following list
            user1.document("""
                            query {
                              user(input: { id: %d }) {
                                following(first: 10) {
                                  edges {
                                    node {
                                      follower { id }
                                      following { id }
                                    }
                                  }
                                }
                              }
                            }
                            """.formatted(user1Id))
                    .execute()
                    .path("user.following.edges")
                    .entityList(Object.class)
                    .hasSize(1)
                    .path("user.following.edges[0].node.following.id")
                    .entity(String.class)
                    .isEqualTo(String.valueOf(user2Id));

            // user1 should appear in user2's followers list
            user2.document("""
                            query {
                              user(input: { id: %d }) {
                                followers(first: 10) {
                                  edges {
                                    node {
                                      follower { id }
                                    }
                                  }
                                }
                              }
                            }
                            """.formatted(user2Id))
                    .execute()
                    .path("user.followers.edges")
                    .entityList(Object.class)
                    .hasSize(1)
                    .path("user.followers.edges[0].node.follower.id")
                    .entity(String.class)
                    .isEqualTo(String.valueOf(user1Id));

            // Verify follower/following counts via user query
            user1.document("""
                            query {
                              user(input: { id: %d }) {
                                followerCount
                                followingCount
                              }
                            }
                            """.formatted(user2Id))
                    .execute()
                    .path("user.followerCount")
                    .entity(Integer.class)
                    .isEqualTo(1)
                    .path("user.followingCount")
                    .entity(Integer.class)
                    .isEqualTo(0);

            // user1 unfollows user2
            unfollowUser(user1, user2Id);

            // following list should now be empty
            user1.document("""
                            query {
                              user(input: { id: %d }) {
                                following(first: 10) {
                                  edges { node { id } }
                                }
                              }
                            }
                            """.formatted(user1Id))
                    .execute()
                    .path("user.following.edges")
                    .entityList(Object.class)
                    .hasSize(0);

            // follower count should drop back to 0
            user1.document("""
                            query {
                              user(input: { id: %d }) {
                                followerCount
                              }
                            }
                            """.formatted(user2Id))
                    .execute()
                    .path("user.followerCount")
                    .entity(Integer.class)
                    .isEqualTo(0);
        }

        @Test
        void unfollow_returnsMutualFollowFlag() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_SUB + "-mutual");
            HttpGraphQlTester user2 = authenticatedTester(USER2_SUB + "-mutual");
            provisionUser(user2);
            Long user1Id = getCurrentUserId(user1);
            Long user2Id = getCurrentUserId(user2);

            // Establish mutual follow
            makeMutualFollow(user1, user2Id, user2, user1Id);

            // user1 unfollows user2 — wasMutualFollow should be true
            user1.document("""
                            mutation {
                              unfollowUser(input: { userId: %d }) {
                                ... on UnfollowUserResponse {
                                  wasMutualFollow
                                }
                              }
                            }
                            """.formatted(user2Id))
                    .execute()
                    .path("unfollowUser.wasMutualFollow")
                    .entity(Boolean.class)
                    .isEqualTo(true);
        }
    }

    @Nested
    class Idempotency {

        private static final String USER1_SUB = "follow-idem-user1";
        private static final String USER2_SUB = "follow-idem-user2";

        @Test
        void followTwice_returnsSameResult() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_SUB);
            HttpGraphQlTester user2 = authenticatedTester(USER2_SUB);
            provisionUser(user2);
            Long user2Id = getCurrentUserId(user2);

            followUser(user1, user2Id);

            // Follow again — should succeed (idempotent: re-follow returns the existing state)
            user1.document("""
                            mutation {
                              followUser(input: { userId: %d }) {
                                __typename
                                ... on FollowUserResponse {
                                  user { id }
                                }
                              }
                            }
                            """.formatted(user2Id))
                    .execute()
                    .path("followUser.__typename")
                    .entity(String.class)
                    .isEqualTo("FollowUserResponse");
        }

        @Test
        void unfollowWhenNotFollowing_returnsSuccess() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_SUB + "-nf");
            HttpGraphQlTester user2 = authenticatedTester(USER2_SUB + "-nf");
            provisionUser(user2);
            Long user2Id = getCurrentUserId(user2);

            // user1 never followed user2 — unfollow should still succeed
            user1.document("""
                            mutation {
                              unfollowUser(input: { userId: %d }) {
                                __typename
                                ... on UnfollowUserResponse {
                                  user { id }
                                  wasMutualFollow
                                }
                              }
                            }
                            """.formatted(user2Id))
                    .execute()
                    .path("unfollowUser.__typename")
                    .entity(String.class)
                    .isEqualTo("UnfollowUserResponse")
                    .path("unfollowUser.wasMutualFollow")
                    .entity(Boolean.class)
                    .isEqualTo(false);
        }
    }

    @Nested
    class RemoveFollower {

        private static final String USER1_SUB = "follow-rm-user1";
        private static final String USER2_SUB = "follow-rm-user2";

        @Test
        void removeFollower_removesFollowRelationship() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_SUB);
            HttpGraphQlTester user2 = authenticatedTester(USER2_SUB);
            provisionUser(user2);
            Long user1Id = getCurrentUserId(user1);
            Long user2Id = getCurrentUserId(user2);

            // user1 follows user2
            followUser(user1, user2Id);

            // user2 removes user1 as follower
            user2.document("""
                            mutation {
                              removeFollower(input: { userId: %d }) {
                                ... on RemoveFollowerResponse {
                                  userId
                                }
                              }
                            }
                            """.formatted(user1Id))
                    .execute()
                    .path("removeFollower.userId")
                    .entity(String.class)
                    .isEqualTo(String.valueOf(user1Id));

            // user2's followers list should now be empty
            user2.document("""
                            query {
                              user(input: { id: %d }) {
                                followers(first: 10) {
                                  edges { node { id } }
                                }
                              }
                            }
                            """.formatted(user2Id))
                    .execute()
                    .path("user.followers.edges")
                    .entityList(Object.class)
                    .hasSize(0);
        }
    }

    @Nested
    class SelfFollow {

        private static final String USER_SUB = "follow-self-user";

        @Test
        void selfFollow_returnsSelfActionError() {
            HttpGraphQlTester user = authenticatedTester(USER_SUB);
            provisionUser(user);
            Long userId = getCurrentUserId(user);

            user.document("""
                            mutation {
                              followUser(input: { userId: %d }) {
                                __typename
                                ... on SelfActionError {
                                  message
                                }
                              }
                            }
                            """.formatted(userId))
                    .execute()
                    .path("followUser.__typename")
                    .entity(String.class)
                    .isEqualTo("SelfActionError");
        }
    }

    @Nested
    class Blocking {

        private static final String USER1_SUB = "follow-blk-user1";
        private static final String USER2_SUB = "follow-blk-user2";

        @Test
        void block_removesFollowsInBothDirections() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_SUB);
            HttpGraphQlTester user2 = authenticatedTester(USER2_SUB);
            provisionUser(user2);
            Long user1Id = getCurrentUserId(user1);
            Long user2Id = getCurrentUserId(user2);

            // Establish mutual follow
            makeMutualFollow(user1, user2Id, user2, user1Id);

            // user1 blocks user2 — follows in both directions should be removed
            user1.document("""
                            mutation {
                              blockUser(input: { userId: %d }) {
                                ... on BlockUserResponse {
                                  userId
                                }
                              }
                            }
                            """.formatted(user2Id))
                    .execute()
                    .path("blockUser.userId")
                    .entity(String.class)
                    .isEqualTo(String.valueOf(user2Id));

            // user1's following list should be empty
            user1.document("""
                            query {
                              user(input: { id: %d }) {
                                following(first: 10) {
                                  edges { node { id } }
                                }
                              }
                            }
                            """.formatted(user1Id))
                    .execute()
                    .path("user.following.edges")
                    .entityList(Object.class)
                    .hasSize(0);

            // user2's following list should be empty
            user2.document("""
                            query {
                              user(input: { id: %d }) {
                                following(first: 10) {
                                  edges { node { id } }
                                }
                              }
                            }
                            """.formatted(user2Id))
                    .execute()
                    .path("user.following.edges")
                    .entityList(Object.class)
                    .hasSize(0);
        }

        @Test
        void cannotFollowBlockedUser_returnsUserBlockedError() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_SUB + "-cf");
            HttpGraphQlTester user2 = authenticatedTester(USER2_SUB + "-cf");
            provisionUser(user2);
            Long user1Id = getCurrentUserId(user1);
            Long user2Id = getCurrentUserId(user2);

            // user1 blocks user2
            user1.document("""
                            mutation {
                              blockUser(input: { userId: %d }) {
                                ... on BlockUserResponse { userId }
                              }
                            }
                            """.formatted(user2Id))
                    .execute()
                    .path("blockUser.userId")
                    .hasValue();

            // user2 tries to follow user1 — should fail with UserBlockedError
            user2.document("""
                            mutation {
                              followUser(input: { userId: %d }) {
                                __typename
                                ... on UserBlockedError {
                                  message
                                }
                              }
                            }
                            """.formatted(user1Id))
                    .execute()
                    .path("followUser.__typename")
                    .entity(String.class)
                    .isEqualTo("UserBlockedError");
        }

        @Test
        void blockedUser_absentFromFollowerAndFollowingLists() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_SUB + "-abs");
            HttpGraphQlTester user2 = authenticatedTester(USER2_SUB + "-abs");
            HttpGraphQlTester user3 = authenticatedTester("follow-blk-user3-abs");
            provisionUser(user2);
            provisionUser(user3);
            Long user1Id = getCurrentUserId(user1);
            Long user2Id = getCurrentUserId(user2);
            Long user3Id = getCurrentUserId(user3);

            // user1 follows user2 and user3
            followUser(user1, user2Id);
            followUser(user1, user3Id);

            // user1 blocks user2
            user1.document("""
                            mutation {
                              blockUser(input: { userId: %d }) {
                                ... on BlockUserResponse { userId }
                              }
                            }
                            """.formatted(user2Id))
                    .execute()
                    .path("blockUser.userId")
                    .hasValue();

            // user1's following list should only contain user3, not user2
            user1.document("""
                            query {
                              user(input: { id: %d }) {
                                following(first: 10) {
                                  edges {
                                    node {
                                      following { id }
                                    }
                                  }
                                }
                              }
                            }
                            """.formatted(user1Id))
                    .execute()
                    .path("user.following.edges")
                    .entityList(Object.class)
                    .hasSize(1)
                    .path("user.following.edges[0].node.following.id")
                    .entity(String.class)
                    .isEqualTo(String.valueOf(user3Id));
        }

        @Test
        void unblock_doesNotRestoreFollows() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_SUB + "-ub");
            HttpGraphQlTester user2 = authenticatedTester(USER2_SUB + "-ub");
            provisionUser(user2);
            Long user1Id = getCurrentUserId(user1);
            Long user2Id = getCurrentUserId(user2);

            // Establish mutual follow, then block
            makeMutualFollow(user1, user2Id, user2, user1Id);
            user1.document("""
                            mutation {
                              blockUser(input: { userId: %d }) {
                                ... on BlockUserResponse { userId }
                              }
                            }
                            """.formatted(user2Id))
                    .execute()
                    .path("blockUser.userId")
                    .hasValue();

            // user1 unblocks user2
            user1.document("""
                            mutation {
                              unblockUser(input: { userId: %d }) {
                                ... on UnblockUserResponse {
                                  userId
                                }
                              }
                            }
                            """.formatted(user2Id))
                    .execute()
                    .path("unblockUser.userId")
                    .entity(String.class)
                    .isEqualTo(String.valueOf(user2Id));

            // Follows should NOT be restored after unblock
            user1.document("""
                            query {
                              user(input: { id: %d }) {
                                following(first: 10) {
                                  edges { node { id } }
                                }
                              }
                            }
                            """.formatted(user1Id))
                    .execute()
                    .path("user.following.edges")
                    .entityList(Object.class)
                    .hasSize(0);
        }
    }

    @Nested
    class DmGate {

        private static final String USER1_SUB = "follow-dm-user1";
        private static final String USER2_SUB = "follow-dm-user2";

        @Test
        void createDirectMessage_withoutMutualFollow_returnsMutualFollowRequiredError() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_SUB);
            HttpGraphQlTester user2 = authenticatedTester(USER2_SUB);
            provisionUser(user2);
            Long user2Id = getCurrentUserId(user2);

            // One-sided follow — not mutual
            followUser(user1, user2Id);

            user1.document("""
                            mutation {
                              createDirectMessage(input: { userId: %d }) {
                                __typename
                                ... on MutualFollowRequiredError {
                                  message
                                }
                              }
                            }
                            """.formatted(user2Id))
                    .execute()
                    .path("createDirectMessage.__typename")
                    .entity(String.class)
                    .isEqualTo("MutualFollowRequiredError");
        }

        @Test
        void createDirectMessage_withMutualFollow_succeeds() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_SUB + "-ok");
            HttpGraphQlTester user2 = authenticatedTester(USER2_SUB + "-ok");
            provisionUser(user2);
            Long user1Id = getCurrentUserId(user1);
            Long user2Id = getCurrentUserId(user2);

            makeMutualFollow(user1, user2Id, user2, user1Id);

            user1.document("""
                            mutation {
                              createDirectMessage(input: { userId: %d }) {
                                __typename
                                ... on CreateDirectMessageResponse {
                                  chatRoom { id }
                                }
                              }
                            }
                            """.formatted(user2Id))
                    .execute()
                    .path("createDirectMessage.__typename")
                    .entity(String.class)
                    .isEqualTo("CreateDirectMessageResponse");
        }

        @Test
        void existingDm_accessibleAfterMutualFollowBreaks() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_SUB + "-brk");
            HttpGraphQlTester user2 = authenticatedTester(USER2_SUB + "-brk");
            provisionUser(user2);
            Long user1Id = getCurrentUserId(user1);
            Long user2Id = getCurrentUserId(user2);

            makeMutualFollow(user1, user2Id, user2, user1Id);

            String chatRoomId = createDirectMessageAndGetId(user1, user2Id);

            // Break mutual follow — user1 unfollows user2
            unfollowUser(user1, user2Id);

            // Chat room should still be queryable by user1
            user1.document("""
                            query {
                              chatRoom(id: %s) {
                                id
                              }
                            }
                            """.formatted(chatRoomId))
                    .execute()
                    .path("chatRoom.id")
                    .entity(String.class)
                    .isEqualTo(chatRoomId);
        }

        @Test
        void cannotSendMessage_afterMutualFollowBreaks() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_SUB + "-nosend");
            HttpGraphQlTester user2 = authenticatedTester(USER2_SUB + "-nosend");
            provisionUser(user2);
            Long user1Id = getCurrentUserId(user1);
            Long user2Id = getCurrentUserId(user2);

            makeMutualFollow(user1, user2Id, user2, user1Id);

            String chatRoomId = createDirectMessageAndGetId(user1, user2Id);

            // Break mutual follow
            unfollowUser(user1, user2Id);

            // user1 tries to send a message — should fail with MutualFollowRequiredError
            user1.document("""
                            mutation {
                              sendChatMessage(input: {
                                textMessage: { chatRoomId: %s, content: "Hello!" }
                              }) {
                                __typename
                                ... on MutualFollowRequiredError {
                                  message
                                }
                              }
                            }
                            """.formatted(chatRoomId))
                    .execute()
                    .path("sendChatMessage.__typename")
                    .entity(String.class)
                    .isEqualTo("MutualFollowRequiredError");
        }

        @Test
        void messagesResume_afterRefollow() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_SUB + "-resume");
            HttpGraphQlTester user2 = authenticatedTester(USER2_SUB + "-resume");
            provisionUser(user2);
            Long user1Id = getCurrentUserId(user1);
            Long user2Id = getCurrentUserId(user2);

            makeMutualFollow(user1, user2Id, user2, user1Id);

            String chatRoomId = createDirectMessageAndGetId(user1, user2Id);

            // Break and restore mutual follow
            unfollowUser(user1, user2Id);
            followUser(user1, user2Id);

            // Sending should succeed again
            user1.document("""
                            mutation {
                              sendChatMessage(input: {
                                textMessage: { chatRoomId: %s, content: "Back again!" }
                              }) {
                                __typename
                                ... on SendChatMessageResponse {
                                  chatMessage {
                                    ... on TextChatMessage {
                                      content
                                    }
                                  }
                                }
                              }
                            }
                            """.formatted(chatRoomId))
                    .execute()
                    .path("sendChatMessage.__typename")
                    .entity(String.class)
                    .isEqualTo("SendChatMessageResponse")
                    .path("sendChatMessage.chatMessage.content")
                    .entity(String.class)
                    .isEqualTo("Back again!");
        }
    }

    @Nested
    class FollowingActivityFeed {

        private static final String USER1_SUB = "follow-feed-user1";
        private static final String USER2_SUB = "follow-feed-user2";
        private static final String USER3_SUB = "follow-feed-user3";

        @Test
        void followingActivityFeed_showsGamesFromFollowedUsers() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_SUB);
            HttpGraphQlTester user2 = authenticatedTester(USER2_SUB);
            provisionUser(user2);
            Long user2Id = getCurrentUserId(user2);

            followUser(user1, user2Id);

            String userId = getCurrentUserId(user2).toString();
            String gameId = createTennisSinglesGameAndGetId(user2);
            addIndividualParticipant(user2, gameId, userId);

            user1.document("""
                            query {
                              followingActivityFeed(first: 10) {
                                edges {
                                  node {
                                    id
                                    sportType
                                  }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("followingActivityFeed.edges")
                    .entityList(Object.class)
                    .hasSize(1);
        }

        @Test
        void followingActivityFeed_excludesGamesFromNonFollowedUsers() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_SUB + "-ex");
            HttpGraphQlTester user3 = authenticatedTester(USER3_SUB + "-ex");
            provisionUser(user3);

            // user1 does not follow user3
            String userId = getCurrentUserId(user3).toString();
            String gameId = createTennisSinglesGameAndGetId(user3);
            addIndividualParticipant(user3, gameId, userId);

            user1.document("""
                            query {
                              followingActivityFeed(first: 10) {
                                edges { node { id } }
                              }
                            }
                            """)
                    .execute()
                    .path("followingActivityFeed.edges")
                    .entityList(Object.class)
                    .hasSize(0);
        }
    }

    @Nested
    class BatchMappings {

        private static final String USER1_SUB = "follow-batch-user1";
        private static final String USER2_SUB = "follow-batch-user2";

        @Test
        void viewerFollowsUser_andUserFollowsViewer_reflectMutualFollow() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_SUB);
            HttpGraphQlTester user2 = authenticatedTester(USER2_SUB);
            provisionUser(user2);
            Long user1Id = getCurrentUserId(user1);
            Long user2Id = getCurrentUserId(user2);

            // user1 follows user2 (one-sided)
            followUser(user1, user2Id);

            // From user1's perspective: viewerFollowsUser=true, userFollowsViewer=false
            user1.document("""
                            query {
                              user(input: { id: %d }) {
                                viewerFollowsUser
                                userFollowsViewer
                              }
                            }
                            """.formatted(user2Id))
                    .execute()
                    .path("user.viewerFollowsUser")
                    .entity(Boolean.class)
                    .isEqualTo(true)
                    .path("user.userFollowsViewer")
                    .entity(Boolean.class)
                    .isEqualTo(false);

            // user2 follows back — now mutual
            followUser(user2, user1Id);

            // From user1's perspective: both true
            user1.document("""
                            query {
                              user(input: { id: %d }) {
                                viewerFollowsUser
                                userFollowsViewer
                              }
                            }
                            """.formatted(user2Id))
                    .execute()
                    .path("user.viewerFollowsUser")
                    .entity(Boolean.class)
                    .isEqualTo(true)
                    .path("user.userFollowsViewer")
                    .entity(Boolean.class)
                    .isEqualTo(true);
        }

        @Test
        void followerCount_andFollowingCount_incrementAndDecrement() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_SUB + "-cnt");
            HttpGraphQlTester user2 = authenticatedTester(USER2_SUB + "-cnt");
            provisionUser(user2);
            Long user2Id = getCurrentUserId(user2);

            // Initial counts should be 0
            user1.document("""
                            query {
                              user(input: { id: %d }) {
                                followerCount
                                followingCount
                              }
                            }
                            """.formatted(user2Id))
                    .execute()
                    .path("user.followerCount")
                    .entity(Integer.class)
                    .isEqualTo(0)
                    .path("user.followingCount")
                    .entity(Integer.class)
                    .isEqualTo(0);

            // user1 follows user2
            followUser(user1, user2Id);

            // user2 now has 1 follower, 0 following
            user1.document("""
                            query {
                              user(input: { id: %d }) {
                                followerCount
                                followingCount
                              }
                            }
                            """.formatted(user2Id))
                    .execute()
                    .path("user.followerCount")
                    .entity(Integer.class)
                    .isEqualTo(1)
                    .path("user.followingCount")
                    .entity(Integer.class)
                    .isEqualTo(0);

            // user1 unfollows user2
            unfollowUser(user1, user2Id);

            // Back to 0
            user1.document("""
                            query {
                              user(input: { id: %d }) {
                                followerCount
                              }
                            }
                            """.formatted(user2Id))
                    .execute()
                    .path("user.followerCount")
                    .entity(Integer.class)
                    .isEqualTo(0);
        }
    }
}
