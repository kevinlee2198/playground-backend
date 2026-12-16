package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import jakarta.persistence.EntityManagerFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class FollowListVisibilityIntegrationTest extends AbstractIntegrationTest {

    private static final String LISTS = """
            id
            followers(first: 20) { edges { node { follower { id } } } }
            following(first: 20) { edges { node { following { id } } } }
            """;

    private record Account(HttpGraphQlTester tester, Long id) {}

    private record Profile(String id, Connection followers, Connection following) {}

    private record Connection(List<Edge> edges) {}

    private record Edge(Link node) {}

    private record Link(Profile follower, Profile following) {}

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    private Account target;
    private Account stranger;
    private Account follower;
    private Account followed;

    @BeforeEach
    void provisionAccounts() {
        target = account("flv-target");
        stranger = account("flv-stranger");
        follower = account("flv-follower");
        followed = account("flv-followed");
        followUser(follower.tester(), target.id());
        followUser(target.tester(), followed.id());
    }

    @Nested
    class ProfileQuery {

        @ParameterizedTest(name = "{0}: signedOut={1}, stranger={2}, follower=true, self=true")
        @CsvSource({"PUBLIC, true, true", "PRIVATE, false, false"})
        void matrix(String visibility, boolean signedOutSees, boolean strangerSees) {
            setProfileVisibility(target, visibility);

            assertLists(profile(graphQlTester, target), signedOutSees);
            assertLists(profile(stranger.tester(), target), strangerSees);
            assertLists(profile(follower.tester(), target), true);
            assertLists(profile(target.tester(), target), true);
        }

        @Test
        void private_pendingFollowRequest_isHidden() {
            setProfileVisibility(target, "PRIVATE");
            sendFollowRequest(stranger, target);

            assertLists(profile(stranger.tester(), target), false);
        }

        @Test
        void private_countsStayVisibleToASignedOutViewer() {
            setProfileVisibility(target, "PRIVATE");

            GraphQlTester.Response response =
                    graphQlTester.document("""
                            query {
                              user(input: { id: %d }) { followerCount followingCount }
                            }
                            """.formatted(target.id())).execute();
            response.errors().verify();
            response.path("user.followerCount").entity(Integer.class).isEqualTo(1);
            response.path("user.followingCount").entity(Integer.class).isEqualTo(1);
        }
    }

    @Nested
    class NestedThroughAPublicProfile {

        @Test
        void aPrivateFollowersLists_hiddenFromAStranger_shownToTheirFollower() {
            followUser(followed.tester(), follower.id());
            setProfileVisibility(follower, "PRIVATE");

            Profile strangerView = onlyFollowerOf(stranger.tester(), target);
            assertThat(strangerView.id()).isEqualTo(follower.id().toString());
            assertThat(strangerView.followers()).isNull();
            assertThat(strangerView.following()).isNull();

            Profile followedView = onlyFollowerOf(followed.tester(), target);
            assertThat(ids(followedView.followers(), Link::follower))
                    .containsExactly(followed.id().toString());
            assertThat(ids(followedView.following(), Link::following))
                    .containsExactly(target.id().toString());
        }

        private static Profile onlyFollowerOf(GraphQlTester viewer, Account owner) {
            GraphQlTester.Response response =
                    viewer.document("""
                            query {
                              user(input: { id: %d }) {
                                followers(first: 20) { edges { node { follower { %s } } } }
                              }
                            }
                            """.formatted(owner.id(), LISTS)).execute();
            response.errors().verify();
            return response.path("user.followers.edges[0].node.follower")
                    .entity(Profile.class)
                    .get();
        }
    }

    @Nested
    class StatementCount {

        @Test
        void hiddenNestedLists_addTheSameStatementsForFiveAndFifteenUsers() {
            Account five = withPrivateFollowers("flv-sc-a", 5);
            Account fifteen = withPrivateFollowers("flv-sc-b", 15);
            awaitEventPublicationsDrained();

            long fiveExtra = nestedListStatements(five);
            long fifteenExtra = nestedListStatements(fifteen);

            assertSoftly(softly -> {
                softly.assertThat(fifteenExtra)
                        .as("statements for 15 users (5 users ran %d)", fiveExtra)
                        .isEqualTo(fiveExtra);
                softly.assertThat(fiveExtra).as("statements").isEqualTo(2);
                softly.assertThat(followerProfiles(fifteen, LISTS)).hasSize(15).allSatisfy(profile -> {
                    assertThat(profile.followers()).isNull();
                    assertThat(profile.following()).isNull();
                });
            });
        }

        private Account withPrivateFollowers(String prefix, int count) {
            Account owner = account(prefix + "-owner");
            for (int i = 0; i < count; i++) {
                Account privateFollower = account(prefix + "-private-" + i);
                followUser(privateFollower.tester(), owner.id());
                setProfileVisibility(privateFollower, "PRIVATE");
            }
            return owner;
        }

        private long nestedListStatements(Account owner) {
            long base = preparedStatements(() -> followerProfiles(owner, "id"));
            return preparedStatements(() -> followerProfiles(owner, LISTS)) - base;
        }

        private List<Profile> followerProfiles(Account owner, String fields) {
            GraphQlTester.Response response = stranger.tester()
                    .document("""
                            query {
                              user(input: { id: %d }) {
                                followers(first: 20) { edges { node { follower { %s } } } }
                              }
                            }
                            """.formatted(owner.id(), fields))
                    .execute();
            response.errors().verify();
            return response.path("user.followers.edges[*].node.follower")
                    .entityList(Profile.class)
                    .get();
        }

        private long preparedStatements(Runnable call) {
            Statistics statistics =
                    entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
            boolean wasEnabled = statistics.isStatisticsEnabled();
            statistics.setStatisticsEnabled(true);
            statistics.clear();
            try {
                call.run();
                return statistics.getPrepareStatementCount();
            } finally {
                statistics.setStatisticsEnabled(wasEnabled);
            }
        }
    }

    private Account account(String sub) {
        HttpGraphQlTester tester = authenticatedTester(sub);
        return new Account(tester, getCurrentUserId(tester));
    }

    private static void setProfileVisibility(Account account, String visibility) {
        account.tester()
                .document("""
                        mutation {
                          updateUserPreferences(input: { profileVisibility: %s }) {
                            ... on UpdateUserPreferencesResponse { preferences { profileVisibility } }
                          }
                        }
                        """.formatted(visibility))
                .execute()
                .path("updateUserPreferences.preferences.profileVisibility")
                .entity(String.class)
                .isEqualTo(visibility);
    }

    private static void sendFollowRequest(Account requester, Account target) {
        requester
                .tester()
                .document("""
                        mutation {
                          followUser(input: { userId: %d }) { __typename }
                        }
                        """.formatted(target.id()))
                .execute()
                .path("followUser.__typename")
                .entity(String.class)
                .isEqualTo("FollowRequestSentResponse");
    }

    private static Profile profile(GraphQlTester viewer, Account owner) {
        GraphQlTester.Response response =
                viewer.document("""
                        query {
                          user(input: { id: %d }) { %s }
                        }
                        """.formatted(owner.id(), LISTS)).execute();
        response.errors().verify();
        return response.path("user").entity(Profile.class).get();
    }

    private void assertLists(Profile profile, boolean visible) {
        if (visible) {
            assertThat(ids(profile.followers(), Link::follower))
                    .containsExactly(follower.id().toString());
            assertThat(ids(profile.following(), Link::following))
                    .containsExactly(followed.id().toString());
        } else {
            assertThat(profile.followers()).isNull();
            assertThat(profile.following()).isNull();
        }
    }

    private static List<String> ids(Connection connection, Function<Link, Profile> side) {
        assertThat(connection).isNotNull();
        List<String> ids = new ArrayList<>();
        for (Edge edge : connection.edges()) {
            ids.add(side.apply(edge.node()).id());
        }
        return ids;
    }
}
