package com.wilton.playground.integration;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class FollowIntegrationTest extends AbstractIntegrationTest {

    private void unfollowUser(HttpGraphQlTester tester, String targetUserId) {
        tester.document("""
                        mutation {
                          unfollowUser(input: { userId: "%s" }) {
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

    private String createDirectMessageAndGetId(HttpGraphQlTester tester, String otherUserId) {
        return tester.document("""
                        mutation {
                          createDirectMessage(input: { userId: "%s" }) {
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
            HttpGraphQlTester follower, String followingId, HttpGraphQlTester following, String followerId) {
        followUser(follower, followingId);
        followUser(following, followerId);
    }

    private void addIndividualParticipant(HttpGraphQlTester tester, String gameId, String playerId) {
        tester.document("""
                        mutation {
                          addGameParticipant(input: {
                            individual: { gameId: %s, playerId: %s }
                          }) {
                            ... on AddGameParticipantResponse {
                              participant { id }
                            }
                          }
                        }
                        """.formatted(gameId, playerId))
                .execute()
                .path("addGameParticipant")
                .hasValue();
    }

    @Nested
    class FollowLifecycle {

        private static final String USER1_ID = "follow-lc-user1";
        private static final String USER2_ID = "follow-lc-user2";

        @Test
        void follow_queriesFollowersAndFollowing_thenUnfollow() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_ID);
            HttpGraphQlTester user2 = authenticatedTester(USER2_ID);
            provisionUser(user2);

            // user1 follows user2
            followUser(user1, USER2_ID);

            // user2 should appear in user1's following list
            user1.document("""
                            query {
                              user(input: { id: "%s" }) {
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
                            """.formatted(USER1_ID))
                    .execute()
                    .path("user.following.edges")
                    .entityList(Object.class)
                    .hasSize(1)
                    .path("user.following.edges[0].node.following.id")
                    .entity(String.class)
                    .isEqualTo(USER2_ID);

            // user1 should appear in user2's followers list
            user2.document("""
                            query {
                              user(input: { id: "%s" }) {
                                followers(first: 10) {
                                  edges {
                                    node {
                                      follower { id }
                                    }
                                  }
                                }
                              }
                            }
                            """.formatted(USER2_ID))
                    .execute()
                    .path("user.followers.edges")
                    .entityList(Object.class)
                    .hasSize(1)
                    .path("user.followers.edges[0].node.follower.id")
                    .entity(String.class)
                    .isEqualTo(USER1_ID);

            // Verify follower/following counts via user query
            user1.document("""
                            query {
                              user(input: { id: "%s" }) {
                                followerCount
                                followingCount
                              }
                            }
                            """.formatted(USER2_ID))
                    .execute()
                    .path("user.followerCount")
                    .entity(Integer.class)
                    .isEqualTo(1)
                    .path("user.followingCount")
                    .entity(Integer.class)
                    .isEqualTo(0);

            // user1 unfollows user2
            unfollowUser(user1, USER2_ID);

            // following list should now be empty
            user1.document("""
                            query {
                              user(input: { id: "%s" }) {
                                following(first: 10) {
                                  edges { node { id } }
                                }
                              }
                            }
                            """.formatted(USER1_ID))
                    .execute()
                    .path("user.following.edges")
                    .entityList(Object.class)
                    .hasSize(0);

            // follower count should drop back to 0
            user1.document("""
                            query {
                              user(input: { id: "%s" }) {
                                followerCount
                              }
                            }
                            """.formatted(USER2_ID))
                    .execute()
                    .path("user.followerCount")
                    .entity(Integer.class)
                    .isEqualTo(0);
        }

        @Test
        void unfollow_returnsMutualFollowFlag() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_ID + "-mutual");
            HttpGraphQlTester user2 = authenticatedTester(USER2_ID + "-mutual");
            provisionUser(user2);

            // Establish mutual follow
            makeMutualFollow(user1, USER2_ID + "-mutual", user2, USER1_ID + "-mutual");

            // user1 unfollows user2 — wasMutualFollow should be true
            user1.document("""
                            mutation {
                              unfollowUser(input: { userId: "%s" }) {
                                ... on UnfollowUserResponse {
                                  wasMutualFollow
                                }
                              }
                            }
                            """.formatted(USER2_ID + "-mutual"))
                    .execute()
                    .path("unfollowUser.wasMutualFollow")
                    .entity(Boolean.class)
                    .isEqualTo(true);
        }
    }

    @Nested
    class Idempotency {

        private static final String USER1_ID = "follow-idem-user1";
        private static final String USER2_ID = "follow-idem-user2";

        @Test
        void followTwice_returnsSameResult() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_ID);
            HttpGraphQlTester user2 = authenticatedTester(USER2_ID);
            provisionUser(user2);

            followUser(user1, USER2_ID);

            // Follow again — should succeed (idempotent: re-follow returns the existing state)
            user1.document("""
                            mutation {
                              followUser(input: { userId: "%s" }) {
                                __typename
                                ... on FollowUserResponse {
                                  user { id }
                                }
                              }
                            }
                            """.formatted(USER2_ID))
                    .execute()
                    .path("followUser.__typename")
                    .entity(String.class)
                    .isEqualTo("FollowUserResponse");
        }

        @Test
        void unfollowWhenNotFollowing_returnsSuccess() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_ID + "-nf");
            HttpGraphQlTester user2 = authenticatedTester(USER2_ID + "-nf");
            provisionUser(user2);

            // user1 never followed user2 — unfollow should still succeed
            user1.document("""
                            mutation {
                              unfollowUser(input: { userId: "%s" }) {
                                __typename
                                ... on UnfollowUserResponse {
                                  user { id }
                                  wasMutualFollow
                                }
                              }
                            }
                            """.formatted(USER2_ID + "-nf"))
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

        private static final String USER1_ID = "follow-rm-user1";
        private static final String USER2_ID = "follow-rm-user2";

        @Test
        void removeFollower_removesFollowRelationship() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_ID);
            HttpGraphQlTester user2 = authenticatedTester(USER2_ID);
            provisionUser(user2);

            // user1 follows user2
            followUser(user1, USER2_ID);

            // user2 removes user1 as follower
            user2.document("""
                            mutation {
                              removeFollower(input: { userId: "%s" }) {
                                ... on RemoveFollowerResponse {
                                  userId
                                }
                              }
                            }
                            """.formatted(USER1_ID))
                    .execute()
                    .path("removeFollower.userId")
                    .entity(String.class)
                    .isEqualTo(USER1_ID);

            // user2's followers list should now be empty
            user2.document("""
                            query {
                              user(input: { id: "%s" }) {
                                followers(first: 10) {
                                  edges { node { id } }
                                }
                              }
                            }
                            """.formatted(USER2_ID))
                    .execute()
                    .path("user.followers.edges")
                    .entityList(Object.class)
                    .hasSize(0);
        }
    }

    @Nested
    class SelfFollow {

        private static final String USER_ID = "follow-self-user";

        @Test
        void selfFollow_returnsSelfActionError() {
            HttpGraphQlTester user = authenticatedTester(USER_ID);
            provisionUser(user);

            user.document("""
                            mutation {
                              followUser(input: { userId: "%s" }) {
                                __typename
                                ... on SelfActionError {
                                  message
                                }
                              }
                            }
                            """.formatted(USER_ID))
                    .execute()
                    .path("followUser.__typename")
                    .entity(String.class)
                    .isEqualTo("SelfActionError");
        }
    }

    @Nested
    class Blocking {

        private static final String USER1_ID = "follow-blk-user1";
        private static final String USER2_ID = "follow-blk-user2";

        @Test
        void block_removesFollowsInBothDirections() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_ID);
            HttpGraphQlTester user2 = authenticatedTester(USER2_ID);
            provisionUser(user2);

            // Establish mutual follow
            makeMutualFollow(user1, USER2_ID, user2, USER1_ID);

            // user1 blocks user2 — follows in both directions should be removed
            user1.document("""
                            mutation {
                              blockUser(input: { userId: "%s" }) {
                                ... on BlockUserResponse {
                                  userId
                                }
                              }
                            }
                            """.formatted(USER2_ID))
                    .execute()
                    .path("blockUser.userId")
                    .entity(String.class)
                    .isEqualTo(USER2_ID);

            // user1's following list should be empty
            user1.document("""
                            query {
                              user(input: { id: "%s" }) {
                                following(first: 10) {
                                  edges { node { id } }
                                }
                              }
                            }
                            """.formatted(USER1_ID))
                    .execute()
                    .path("user.following.edges")
                    .entityList(Object.class)
                    .hasSize(0);

            // user2's following list should be empty
            user2.document("""
                            query {
                              user(input: { id: "%s" }) {
                                following(first: 10) {
                                  edges { node { id } }
                                }
                              }
                            }
                            """.formatted(USER2_ID))
                    .execute()
                    .path("user.following.edges")
                    .entityList(Object.class)
                    .hasSize(0);
        }

        @Test
        void cannotFollowBlockedUser_returnsUserBlockedError() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_ID + "-cf");
            HttpGraphQlTester user2 = authenticatedTester(USER2_ID + "-cf");
            provisionUser(user2);

            // user1 blocks user2
            user1.document("""
                            mutation {
                              blockUser(input: { userId: "%s" }) {
                                ... on BlockUserResponse { userId }
                              }
                            }
                            """.formatted(USER2_ID + "-cf"))
                    .execute()
                    .path("blockUser.userId")
                    .hasValue();

            // user2 tries to follow user1 — should fail with UserBlockedError
            user2.document("""
                            mutation {
                              followUser(input: { userId: "%s" }) {
                                __typename
                                ... on UserBlockedError {
                                  message
                                }
                              }
                            }
                            """.formatted(USER1_ID + "-cf"))
                    .execute()
                    .path("followUser.__typename")
                    .entity(String.class)
                    .isEqualTo("UserBlockedError");
        }

        @Test
        void blockedUser_absentFromFollowerAndFollowingLists() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_ID + "-abs");
            HttpGraphQlTester user2 = authenticatedTester(USER2_ID + "-abs");
            HttpGraphQlTester user3 = authenticatedTester("follow-blk-user3-abs");
            provisionUser(user2);
            provisionUser(user3);

            // user1 follows user2 and user3
            followUser(user1, USER2_ID + "-abs");
            followUser(user1, "follow-blk-user3-abs");

            // user1 blocks user2
            user1.document("""
                            mutation {
                              blockUser(input: { userId: "%s" }) {
                                ... on BlockUserResponse { userId }
                              }
                            }
                            """.formatted(USER2_ID + "-abs"))
                    .execute()
                    .path("blockUser.userId")
                    .hasValue();

            // user1's following list should only contain user3, not user2
            user1.document("""
                            query {
                              user(input: { id: "%s" }) {
                                following(first: 10) {
                                  edges {
                                    node {
                                      following { id }
                                    }
                                  }
                                }
                              }
                            }
                            """.formatted(USER1_ID + "-abs"))
                    .execute()
                    .path("user.following.edges")
                    .entityList(Object.class)
                    .hasSize(1)
                    .path("user.following.edges[0].node.following.id")
                    .entity(String.class)
                    .isEqualTo("follow-blk-user3-abs");
        }

        @Test
        void unblock_doesNotRestoreFollows() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_ID + "-ub");
            HttpGraphQlTester user2 = authenticatedTester(USER2_ID + "-ub");
            provisionUser(user2);

            // Establish mutual follow, then block
            makeMutualFollow(user1, USER2_ID + "-ub", user2, USER1_ID + "-ub");
            user1.document("""
                            mutation {
                              blockUser(input: { userId: "%s" }) {
                                ... on BlockUserResponse { userId }
                              }
                            }
                            """.formatted(USER2_ID + "-ub"))
                    .execute()
                    .path("blockUser.userId")
                    .hasValue();

            // user1 unblocks user2
            user1.document("""
                            mutation {
                              unblockUser(input: { userId: "%s" }) {
                                ... on UnblockUserResponse {
                                  userId
                                }
                              }
                            }
                            """.formatted(USER2_ID + "-ub"))
                    .execute()
                    .path("unblockUser.userId")
                    .entity(String.class)
                    .isEqualTo(USER2_ID + "-ub");

            // Follows should NOT be restored after unblock
            user1.document("""
                            query {
                              user(input: { id: "%s" }) {
                                following(first: 10) {
                                  edges { node { id } }
                                }
                              }
                            }
                            """.formatted(USER1_ID + "-ub"))
                    .execute()
                    .path("user.following.edges")
                    .entityList(Object.class)
                    .hasSize(0);
        }
    }

    @Nested
    class DmGate {

        private static final String USER1_ID = "follow-dm-user1";
        private static final String USER2_ID = "follow-dm-user2";

        @Test
        void createDirectMessage_withoutMutualFollow_returnsMutualFollowRequiredError() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_ID);
            HttpGraphQlTester user2 = authenticatedTester(USER2_ID);
            provisionUser(user2);

            // One-sided follow — not mutual
            followUser(user1, USER2_ID);

            user1.document("""
                            mutation {
                              createDirectMessage(input: { userId: "%s" }) {
                                __typename
                                ... on MutualFollowRequiredError {
                                  message
                                }
                              }
                            }
                            """.formatted(USER2_ID))
                    .execute()
                    .path("createDirectMessage.__typename")
                    .entity(String.class)
                    .isEqualTo("MutualFollowRequiredError");
        }

        @Test
        void createDirectMessage_withMutualFollow_succeeds() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_ID + "-ok");
            HttpGraphQlTester user2 = authenticatedTester(USER2_ID + "-ok");
            provisionUser(user2);

            makeMutualFollow(user1, USER2_ID + "-ok", user2, USER1_ID + "-ok");

            user1.document("""
                            mutation {
                              createDirectMessage(input: { userId: "%s" }) {
                                __typename
                                ... on CreateDirectMessageResponse {
                                  chatRoom { id }
                                }
                              }
                            }
                            """.formatted(USER2_ID + "-ok"))
                    .execute()
                    .path("createDirectMessage.__typename")
                    .entity(String.class)
                    .isEqualTo("CreateDirectMessageResponse");
        }

        @Test
        void existingDm_accessibleAfterMutualFollowBreaks() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_ID + "-brk");
            HttpGraphQlTester user2 = authenticatedTester(USER2_ID + "-brk");
            provisionUser(user2);

            makeMutualFollow(user1, USER2_ID + "-brk", user2, USER1_ID + "-brk");

            String chatRoomId = createDirectMessageAndGetId(user1, USER2_ID + "-brk");

            // Break mutual follow — user1 unfollows user2
            unfollowUser(user1, USER2_ID + "-brk");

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
            HttpGraphQlTester user1 = authenticatedTester(USER1_ID + "-nosend");
            HttpGraphQlTester user2 = authenticatedTester(USER2_ID + "-nosend");
            provisionUser(user2);

            makeMutualFollow(user1, USER2_ID + "-nosend", user2, USER1_ID + "-nosend");

            String chatRoomId = createDirectMessageAndGetId(user1, USER2_ID + "-nosend");

            // Break mutual follow
            unfollowUser(user1, USER2_ID + "-nosend");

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
            HttpGraphQlTester user1 = authenticatedTester(USER1_ID + "-resume");
            HttpGraphQlTester user2 = authenticatedTester(USER2_ID + "-resume");
            provisionUser(user2);

            makeMutualFollow(user1, USER2_ID + "-resume", user2, USER1_ID + "-resume");

            String chatRoomId = createDirectMessageAndGetId(user1, USER2_ID + "-resume");

            // Break and restore mutual follow
            unfollowUser(user1, USER2_ID + "-resume");
            followUser(user1, USER2_ID + "-resume");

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

        private static final String USER1_ID = "follow-feed-user1";
        private static final String USER2_ID = "follow-feed-user2";
        private static final String USER3_ID = "follow-feed-user3";

        @Test
        void followingActivityFeed_showsGamesFromFollowedUsers() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_ID);
            HttpGraphQlTester user2 = authenticatedTester(USER2_ID);
            provisionUser(user2);

            followUser(user1, USER2_ID);

            String playerId = getPlayerIdForUser(user2);
            String gameId = createTennisSinglesGameAndGetId(user2);
            addIndividualParticipant(user2, gameId, playerId);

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
            HttpGraphQlTester user1 = authenticatedTester(USER1_ID + "-ex");
            HttpGraphQlTester user3 = authenticatedTester(USER3_ID + "-ex");
            provisionUser(user3);

            // user1 does not follow user3
            String playerId = getPlayerIdForUser(user3);
            String gameId = createTennisSinglesGameAndGetId(user3);
            addIndividualParticipant(user3, gameId, playerId);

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

        private static final String USER1_ID = "follow-batch-user1";
        private static final String USER2_ID = "follow-batch-user2";

        @Test
        void viewerFollowsUser_andUserFollowsViewer_reflectMutualFollow() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_ID);
            HttpGraphQlTester user2 = authenticatedTester(USER2_ID);
            provisionUser(user2);

            // user1 follows user2 (one-sided)
            followUser(user1, USER2_ID);

            // From user1's perspective: viewerFollowsUser=true, userFollowsViewer=false
            user1.document("""
                            query {
                              user(input: { id: "%s" }) {
                                viewerFollowsUser
                                userFollowsViewer
                              }
                            }
                            """.formatted(USER2_ID))
                    .execute()
                    .path("user.viewerFollowsUser")
                    .entity(Boolean.class)
                    .isEqualTo(true)
                    .path("user.userFollowsViewer")
                    .entity(Boolean.class)
                    .isEqualTo(false);

            // user2 follows back — now mutual
            followUser(user2, USER1_ID);

            // From user1's perspective: both true
            user1.document("""
                            query {
                              user(input: { id: "%s" }) {
                                viewerFollowsUser
                                userFollowsViewer
                              }
                            }
                            """.formatted(USER2_ID))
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
            HttpGraphQlTester user1 = authenticatedTester(USER1_ID + "-cnt");
            HttpGraphQlTester user2 = authenticatedTester(USER2_ID + "-cnt");
            provisionUser(user2);

            // Initial counts should be 0
            user1.document("""
                            query {
                              user(input: { id: "%s" }) {
                                followerCount
                                followingCount
                              }
                            }
                            """.formatted(USER2_ID + "-cnt"))
                    .execute()
                    .path("user.followerCount")
                    .entity(Integer.class)
                    .isEqualTo(0)
                    .path("user.followingCount")
                    .entity(Integer.class)
                    .isEqualTo(0);

            // user1 follows user2
            followUser(user1, USER2_ID + "-cnt");

            // user2 now has 1 follower, 0 following
            user1.document("""
                            query {
                              user(input: { id: "%s" }) {
                                followerCount
                                followingCount
                              }
                            }
                            """.formatted(USER2_ID + "-cnt"))
                    .execute()
                    .path("user.followerCount")
                    .entity(Integer.class)
                    .isEqualTo(1)
                    .path("user.followingCount")
                    .entity(Integer.class)
                    .isEqualTo(0);

            // user1 unfollows user2
            unfollowUser(user1, USER2_ID + "-cnt");

            // Back to 0
            user1.document("""
                            query {
                              user(input: { id: "%s" }) {
                                followerCount
                              }
                            }
                            """.formatted(USER2_ID + "-cnt"))
                    .execute()
                    .path("user.followerCount")
                    .entity(Integer.class)
                    .isEqualTo(0);
        }
    }
}
