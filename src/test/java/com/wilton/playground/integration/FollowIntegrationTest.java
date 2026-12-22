package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class FollowIntegrationTest extends AbstractIntegrationTest {

    private final Map<String, String> names = new HashMap<>();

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

            followUser(user1, user2Id);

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

            unfollowUser(user1, user2Id);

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

            makeMutualFollow(user1, user2Id, user2, user1Id);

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

            followUser(user1, user2Id);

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

            makeMutualFollow(user1, user2Id, user2, user1Id);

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

            followUser(user1, user2Id);
            followUser(user1, user3Id);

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
    class FollowListsAcrossABlock {

        @Test
        void viewerReadsUsersFollowers_personInABlockNotListed() {
            HttpGraphQlTester owner = account("lists-fr-owner", "owner");
            HttpGraphQlTester blocker = account("lists-fr-blocker", "blocker");
            HttpGraphQlTester other = account("lists-fr-other", "other");
            HttpGraphQlTester viewer = account("lists-fr-viewer", "viewer");
            Long ownerId = getCurrentUserId(owner);
            followUser(blocker, ownerId);
            followUser(other, ownerId);
            block(blocker, getCurrentUserId(viewer));

            assertThat(listed(page(viewer, ownerId, "followers", "first: 10"), "followers"))
                    .containsExactly("other");
        }

        @Test
        void viewerReadsUsersFollowing_personInABlockNotListed() {
            HttpGraphQlTester owner = account("lists-fg-owner", "owner");
            HttpGraphQlTester blocked = account("lists-fg-blocked", "blocked");
            HttpGraphQlTester blocker = account("lists-fg-blocker", "blocker");
            HttpGraphQlTester other = account("lists-fg-other", "other");
            HttpGraphQlTester viewer = account("lists-fg-viewer", "viewer");
            followUser(owner, getCurrentUserId(blocked));
            followUser(owner, getCurrentUserId(blocker));
            followUser(owner, getCurrentUserId(other));
            block(viewer, getCurrentUserId(blocked));
            block(blocker, getCurrentUserId(viewer));

            assertThat(listed(page(viewer, getCurrentUserId(owner), "following", "first: 10"), "following"))
                    .containsExactly("other");
        }

        @Test
        void firstOne_newestFollowerInABlock_returnsTheNext_hasNextPageRight() {
            HttpGraphQlTester owner = account("lists-f1-owner", "owner");
            HttpGraphQlTester viewer = account("lists-f1-viewer", "viewer");
            Long ownerId = getCurrentUserId(owner);
            followUser(account("lists-f1-a", "a"), ownerId);
            followUser(account("lists-f1-b", "b"), ownerId);
            HttpGraphQlTester newest = account("lists-f1-x", "x");
            followUser(newest, ownerId);
            block(newest, getCurrentUserId(viewer));

            GraphQlTester.Response page = page(viewer, ownerId, "followers", "first: 1");

            assertThat(listed(page, "followers")).containsExactly("b");
            page.path("user.followers.pageInfo.hasNextPage")
                    .entity(Boolean.class)
                    .isEqualTo(true);
        }

        @Test
        void pageOfTwo_middleRowInABlock_pageIsFull() {
            HttpGraphQlTester owner = account("lists-p2-owner", "owner");
            HttpGraphQlTester viewer = account("lists-p2-viewer", "viewer");
            Long ownerId = getCurrentUserId(owner);
            followUser(account("lists-p2-a", "a"), ownerId);
            followUser(account("lists-p2-b", "b"), ownerId);
            HttpGraphQlTester middle = account("lists-p2-x", "x");
            followUser(middle, ownerId);
            followUser(account("lists-p2-c", "c"), ownerId);
            block(viewer, getCurrentUserId(middle));

            assertThat(listed(page(viewer, ownerId, "followers", "first: 2"), "followers"))
                    .containsExactly("c", "b");
        }

        @Test
        void lastOne_backward_skipsThePersonInABlock() {
            HttpGraphQlTester owner = account("lists-l1-owner", "owner");
            HttpGraphQlTester viewer = account("lists-l1-viewer", "viewer");
            Long ownerId = getCurrentUserId(owner);
            followUser(account("lists-l1-b", "b"), ownerId);
            HttpGraphQlTester between = account("lists-l1-x", "x");
            followUser(between, ownerId);
            followUser(account("lists-l1-a", "a"), ownerId);
            followUser(account("lists-l1-c", "c"), ownerId);
            block(between, getCurrentUserId(viewer));
            String oldestCursor = page(owner, ownerId, "followers", "first: 4")
                    .path("user.followers.pageInfo.endCursor")
                    .entity(String.class)
                    .get();

            GraphQlTester.Response page =
                    page(viewer, ownerId, "followers", "last: 1, before: \"%s\"".formatted(oldestCursor));

            assertThat(listed(page, "followers")).containsExactly("a");
            page.path("user.followers.pageInfo.hasPreviousPage")
                    .entity(Boolean.class)
                    .isEqualTo(true);
            page.path("user.followers.pageInfo.hasNextPage")
                    .entity(Boolean.class)
                    .isEqualTo(false);

            GraphQlTester.Response newest = page(
                    viewer,
                    ownerId,
                    "followers",
                    "last: 1, before: \"%s\""
                            .formatted(page.path("user.followers.pageInfo.startCursor")
                                    .entity(String.class)
                                    .get()));

            assertThat(listed(newest, "followers")).containsExactly("c");
            newest.path("user.followers.pageInfo.hasPreviousPage")
                    .entity(Boolean.class)
                    .isEqualTo(false);
        }

        @Test
        void lastWithoutBefore_returnsTheEndOfTheList() {
            HttpGraphQlTester owner = account("lists-end-owner", "owner");
            Long ownerId = getCurrentUserId(owner);
            for (String name : List.of("a", "b", "c")) {
                followUser(account("lists-end-" + name, name), ownerId);
            }

            GraphQlTester.Response page = page(owner, ownerId, "followers", "last: 2");

            assertThat(listed(page, "followers")).containsExactly("b", "a");
            page.path("user.followers.pageInfo.hasPreviousPage")
                    .entity(Boolean.class)
                    .isEqualTo(true);
            page.path("user.followers.pageInfo.hasNextPage")
                    .entity(Boolean.class)
                    .isEqualTo(false);
        }

        @Test
        void cursorIssuedBeforeABlock_laterPageSkipsThePeopleNowInABlock_pageIsFull() {
            HttpGraphQlTester owner = account("lists-old-owner", "owner");
            HttpGraphQlTester viewer = account("lists-old-viewer", "viewer");
            Long ownerId = getCurrentUserId(owner);
            Map<String, HttpGraphQlTester> followers = new HashMap<>();
            for (String name : List.of("a", "b", "c", "d", "e")) {
                HttpGraphQlTester follower = account("lists-old-" + name, name);
                followUser(follower, ownerId);
                followers.put(name, follower);
            }
            GraphQlTester.Response first = page(viewer, ownerId, "followers", "first: 2");
            assertThat(listed(first, "followers")).containsExactly("e", "d");
            String cursorOnD = first.path("user.followers.pageInfo.endCursor")
                    .entity(String.class)
                    .get();
            block(viewer, getCurrentUserId(followers.get("d")));
            block(followers.get("c"), getCurrentUserId(viewer));

            GraphQlTester.Response next =
                    page(viewer, ownerId, "followers", "first: 2, after: \"%s\"".formatted(cursorOnD));

            assertThat(listed(next, "followers")).containsExactly("b", "a");
            next.path("user.followers.pageInfo.hasNextPage")
                    .entity(Boolean.class)
                    .isEqualTo(false);
        }

        @Test
        void cursorsWalkTheWholeList_eachFollowerOnce() {
            HttpGraphQlTester owner = account("lists-walk-owner", "owner");
            HttpGraphQlTester viewer = account("lists-walk-viewer", "viewer");
            Long ownerId = getCurrentUserId(owner);
            for (String name : List.of("f1", "f2", "f3", "f4", "f5", "f6", "f7")) {
                HttpGraphQlTester follower = account("lists-walk-" + name, name);
                followUser(follower, ownerId);
                if (name.equals("f4")) {
                    block(follower, getCurrentUserId(viewer));
                } else if (name.equals("f5")) {
                    block(viewer, getCurrentUserId(follower));
                }
            }

            assertThat(walk(viewer, ownerId)).containsExactly("f7", "f6", "f3", "f2", "f1");
        }

        @Test
        void noBlocks_sameAsBefore() {
            HttpGraphQlTester owner = account("lists-none-owner", "owner");
            HttpGraphQlTester viewer = account("lists-none-viewer", "viewer");
            Long ownerId = getCurrentUserId(owner);
            for (String name : List.of("a", "b", "c")) {
                followUser(account("lists-none-" + name, name), ownerId);
            }

            assertThat(walk(viewer, ownerId)).containsExactly("c", "b", "a");
        }

        private List<String> walk(HttpGraphQlTester viewer, Long ownerId) {
            List<String> seen = new ArrayList<>();
            String window = "first: 2";
            for (int pages = 0; pages < 10; pages++) {
                GraphQlTester.Response page = page(viewer, ownerId, "followers", window);
                seen.addAll(listed(page, "followers"));
                if (!page.path("user.followers.pageInfo.hasNextPage")
                        .entity(Boolean.class)
                        .get()) {
                    return seen;
                }
                window = "first: 2, after: \"%s\""
                        .formatted(page.path("user.followers.pageInfo.endCursor")
                                .entity(String.class)
                                .get());
            }
            throw new AssertionError("the list did not end within 10 pages");
        }

        private List<String> listed(GraphQlTester.Response page, String list) {
            return named(page.path("user.%s.edges[*].node.%s.id".formatted(list, side(list)))
                    .entityList(String.class)
                    .get());
        }

        private static String side(String list) {
            return list.equals("followers") ? "follower" : "following";
        }

        private static GraphQlTester.Response page(HttpGraphQlTester viewer, Long ownerId, String list, String window) {
            GraphQlTester.Response response = viewer.document("""
                            query {
                              user(input: { id: %d }) {
                                %s(%s) {
                                  edges { node { %s { id } } }
                                  pageInfo { hasNextPage hasPreviousPage startCursor endCursor }
                                }
                              }
                            }
                            """.formatted(ownerId, list, window, side(list)))
                    .execute();
            response.errors().verify();
            return response;
        }
    }

    @Nested
    class MutualFollowsPaging {

        @Test
        void pageWithNoMutualFollow_doesNotEndTheList() {
            HttpGraphQlTester viewer = account("mutual-gap-viewer", "viewer");
            Long viewerId = getCurrentUserId(viewer);
            followUser(viewer, getCurrentUserId(account("mutual-gap-n1", "n1")));
            mutual(viewer, viewerId, "mutual-gap-m1", "m1");
            mutual(viewer, viewerId, "mutual-gap-m2", "m2");
            followUser(viewer, getCurrentUserId(account("mutual-gap-n2", "n2")));
            followUser(viewer, getCurrentUserId(account("mutual-gap-n3", "n3")));

            assertThat(listed(mutualFollows(viewer, "first: 2"))).containsExactly("m2", "m1");
        }

        @Test
        void mutualFollows_newestFirst_cursorsWalkAll() {
            HttpGraphQlTester viewer = account("mutual-walk-viewer", "viewer");
            Long viewerId = getCurrentUserId(viewer);
            mutual(viewer, viewerId, "mutual-walk-m1", "m1");
            mutual(viewer, viewerId, "mutual-walk-m2", "m2");
            mutual(viewer, viewerId, "mutual-walk-m3", "m3");

            GraphQlTester.Response first = mutualFollows(viewer, "first: 2");
            assertThat(listed(first)).containsExactly("m3", "m2");
            first.path("mutualFollows.pageInfo.hasNextPage")
                    .entity(Boolean.class)
                    .isEqualTo(true);
            String endCursor = first.path("mutualFollows.pageInfo.endCursor")
                    .entity(String.class)
                    .get();

            GraphQlTester.Response second = mutualFollows(viewer, "first: 2, after: \"%s\"".formatted(endCursor));
            assertThat(listed(second)).containsExactly("m1");
            second.path("mutualFollows.pageInfo.hasNextPage")
                    .entity(Boolean.class)
                    .isEqualTo(false);
        }

        private void mutual(HttpGraphQlTester viewer, Long viewerId, String sub, String name) {
            HttpGraphQlTester other = account(sub, name);
            followUser(viewer, getCurrentUserId(other));
            followUser(other, viewerId);
        }

        private List<String> listed(GraphQlTester.Response page) {
            return named(page.path("mutualFollows.edges[*].node.id")
                    .entityList(String.class)
                    .get());
        }

        private static GraphQlTester.Response mutualFollows(HttpGraphQlTester viewer, String window) {
            GraphQlTester.Response response =
                    viewer.document("""
                            query {
                              mutualFollows(%s) {
                                edges { node { id } }
                                pageInfo { hasNextPage endCursor }
                              }
                            }
                            """.formatted(window)).execute();
            response.errors().verify();
            return response;
        }
    }

    private HttpGraphQlTester account(String sub, String name) {
        HttpGraphQlTester tester = authenticatedTester(sub);
        names.put(String.valueOf(getCurrentUserId(tester)), name);
        return tester;
    }

    private List<String> named(List<String> ids) {
        return ids.stream().map(id -> names.getOrDefault(id, "someone else")).toList();
    }

    private static void block(HttpGraphQlTester blocker, Long blockedId) {
        blocker.document("""
                        mutation { blockUser(input: { userId: %d }) { __typename } }
                        """.formatted(blockedId))
                .execute()
                .path("blockUser.__typename")
                .entity(String.class)
                .isEqualTo("BlockUserResponse");
    }

    @Nested
    class Paging {

        @Test
        void followers_secondPageAfterTheEndCursor_holdsTheOtherFollower() {
            HttpGraphQlTester owner = authenticatedTester("follow-page-owner");
            HttpGraphQlTester first = authenticatedTester("follow-page-first");
            HttpGraphQlTester second = authenticatedTester("follow-page-second");
            Long ownerId = getCurrentUserId(owner);
            Long firstId = getCurrentUserId(first);
            Long secondId = getCurrentUserId(second);
            followUser(first, ownerId);
            followUser(second, ownerId);

            GraphQlTester.Response pageOne = followersPage(owner, ownerId, "");
            pageOne.path("user.followers.edges[*].node.follower.id")
                    .entityList(String.class)
                    .containsExactly(String.valueOf(secondId));
            pageOne.path("user.followers.pageInfo.hasNextPage")
                    .entity(Boolean.class)
                    .isEqualTo(true);
            String endCursor = pageOne.path("user.followers.pageInfo.endCursor")
                    .entity(String.class)
                    .get();

            GraphQlTester.Response pageTwo = followersPage(owner, ownerId, ", after: \"%s\"".formatted(endCursor));
            pageTwo.path("user.followers.edges[*].node.follower.id")
                    .entityList(String.class)
                    .containsExactly(String.valueOf(firstId));
            pageTwo.path("user.followers.pageInfo.hasNextPage")
                    .entity(Boolean.class)
                    .isEqualTo(false);
        }

        private static GraphQlTester.Response followersPage(HttpGraphQlTester viewer, Long ownerId, String after) {
            GraphQlTester.Response response =
                    viewer.document("""
                            query {
                              user(input: { id: %d }) {
                                followers(first: 1%s) {
                                  edges { node { follower { id } } }
                                  pageInfo { hasNextPage endCursor }
                                }
                              }
                            }
                            """.formatted(ownerId, after)).execute();
            response.errors().verify();
            return response;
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

            unfollowUser(user1, user2Id);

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

            unfollowUser(user1, user2Id);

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

            unfollowUser(user1, user2Id);
            followUser(user1, user2Id);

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

            followUser(user1, user2Id);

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

            followUser(user2, user1Id);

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

            followUser(user1, user2Id);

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

            unfollowUser(user1, user2Id);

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
