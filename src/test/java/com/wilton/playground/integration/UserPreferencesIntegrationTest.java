package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class UserPreferencesIntegrationTest extends AbstractIntegrationTest {

    @Nested
    class PreferencesCreatedOnRegistration {

        private static final String USER_ID = "user-prefs-defaults";

        @Test
        void me_preferences_returnsDefaults() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);

            tester.document("""
                            query {
                              me {
                                preferences {
                                  measurementUnit
                                  notificationsEnabled
                                  emailDigestFrequency
                                  profileVisibility
                                  showOnlineStatus
                                  showGameHistory
                                  showStatistics
                                  preferredSports
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("me.preferences.measurementUnit")
                    .entity(String.class)
                    .isEqualTo("METRIC")
                    .path("me.preferences.notificationsEnabled")
                    .entity(Boolean.class)
                    .isEqualTo(true)
                    .path("me.preferences.emailDigestFrequency")
                    .entity(String.class)
                    .isEqualTo("WEEKLY")
                    .path("me.preferences.profileVisibility")
                    .entity(String.class)
                    .isEqualTo("PUBLIC")
                    .path("me.preferences.showOnlineStatus")
                    .entity(Boolean.class)
                    .isEqualTo(true)
                    .path("me.preferences.showGameHistory")
                    .entity(Boolean.class)
                    .isEqualTo(true)
                    .path("me.preferences.showStatistics")
                    .entity(Boolean.class)
                    .isEqualTo(true)
                    .path("me.preferences.preferredSports")
                    .entityList(String.class)
                    .hasSize(0);
        }
    }

    @Nested
    class ProfileVisibilityEnforcement {

        private static final String TARGET_USER_ID = "vis-target";
        private static final String TARGET_USERNAME = "vis-target";
        private static final String TARGET_DISPLAY_NAME = TARGET_USERNAME;
        private static final String VIEWER_USER_ID = "vis-viewer";

        private void setTargetProfilePrivate(HttpGraphQlTester targetTester) {
            targetTester
                    .document("""
                            mutation {
                              updateUserPreferences(input: { profileVisibility: PRIVATE }) {
                                ... on UpdateUserPreferencesResponse {
                                  preferences { profileVisibility }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("updateUserPreferences.preferences.profileVisibility")
                    .entity(String.class)
                    .isEqualTo("PRIVATE");
        }

        @Test
        void publicUserVisibleToEveryone() {
            HttpGraphQlTester targetTester = authenticatedTester(TARGET_USER_ID, TARGET_USERNAME);
            provisionUser(targetTester);

            HttpGraphQlTester viewerTester = authenticatedTester(VIEWER_USER_ID);
            provisionUser(viewerTester);

            viewerTester
                    .document("""
                            query {
                              user(input: { username: "vis-target" }) {
                                id
                              }
                            }
                            """)
                    .execute()
                    .path("user.id")
                    .entity(String.class)
                    .isEqualTo(TARGET_USER_ID);
        }

        @Test
        void privateUserNotVisibleToNonFollower() {
            HttpGraphQlTester targetTester = authenticatedTester(TARGET_USER_ID, TARGET_USERNAME);
            provisionUser(targetTester);
            setTargetProfilePrivate(targetTester);

            HttpGraphQlTester viewerTester = authenticatedTester(VIEWER_USER_ID);
            provisionUser(viewerTester);

            viewerTester
                    .document("""
                            query {
                              user(input: { username: "vis-target" }) {
                                profileVisibility
                                username
                                displayName
                                firstName
                                lastName
                                biography
                              }
                            }
                            """)
                    .execute()
                    .path("user.profileVisibility")
                    .entity(String.class)
                    .isEqualTo("PRIVATE")
                    .path("user.username")
                    .entity(String.class)
                    .isEqualTo(TARGET_USERNAME)
                    .path("user.displayName")
                    .entity(String.class)
                    .isEqualTo(TARGET_DISPLAY_NAME)
                    .path("user.firstName")
                    .valueIsNull()
                    .path("user.lastName")
                    .valueIsNull()
                    .path("user.biography")
                    .valueIsNull();
        }

        @Test
        void privateUserVisibleToFollower() {
            HttpGraphQlTester targetTester = authenticatedTester(TARGET_USER_ID, TARGET_USERNAME);
            provisionUser(targetTester);

            HttpGraphQlTester viewerTester = authenticatedTester(VIEWER_USER_ID);
            provisionUser(viewerTester);

            // Viewer follows target while still PUBLIC (instant follow)
            viewerTester
                    .document("""
                            mutation {
                              followUser(input: { userId: "%s" }) {
                                ... on FollowUserResponse {
                                  user { id }
                                }
                              }
                            }
                            """.formatted(TARGET_USER_ID))
                    .execute()
                    .path("followUser.user.id")
                    .entity(String.class)
                    .isEqualTo(TARGET_USER_ID);

            // Target sets profile PRIVATE after viewer already follows
            setTargetProfilePrivate(targetTester);

            viewerTester
                    .document("""
                            query {
                              user(input: { username: "vis-target" }) {
                                id
                              }
                            }
                            """)
                    .execute()
                    .path("user.id")
                    .entity(String.class)
                    .isEqualTo(TARGET_USER_ID);
        }

        @Test
        void privateUserVisibleToSelf() {
            HttpGraphQlTester targetTester = authenticatedTester(TARGET_USER_ID, TARGET_USERNAME);
            provisionUser(targetTester);
            setTargetProfilePrivate(targetTester);

            targetTester
                    .document("""
                            query {
                              user(input: { id: "%s" }) {
                                id
                              }
                            }
                            """.formatted(TARGET_USER_ID))
                    .execute()
                    .path("user.id")
                    .entity(String.class)
                    .isEqualTo(TARGET_USER_ID);
        }

        @Test
        void followerCanSeeFullProfile() {
            HttpGraphQlTester targetTester =
                    authenticatedTester(TARGET_USER_ID + "-follower", TARGET_USERNAME + "-follower");
            provisionUser(targetTester);

            HttpGraphQlTester viewerTester = authenticatedTester(VIEWER_USER_ID + "-follower");
            provisionUser(viewerTester);

            // Viewer follows target while still PUBLIC (instant follow)
            viewerTester
                    .document("""
                            mutation {
                              followUser(input: { userId: "%s" }) {
                                ... on FollowUserResponse {
                                  user { id }
                                }
                              }
                            }
                            """.formatted(TARGET_USER_ID + "-follower"))
                    .execute()
                    .path("followUser.user.id")
                    .entity(String.class)
                    .isEqualTo(TARGET_USER_ID + "-follower");

            // Target sets profile PRIVATE after viewer already follows
            setTargetProfilePrivate(targetTester);

            // Full profile is visible to follower
            viewerTester
                    .document("""
                            query {
                              user(input: { id: "%s" }) {
                                profileVisibility
                                firstName
                                lastName
                              }
                            }
                            """.formatted(TARGET_USER_ID + "-follower"))
                    .execute()
                    .path("user.profileVisibility")
                    .entity(String.class)
                    .isEqualTo("PRIVATE")
                    .path("user.firstName")
                    .entity(String.class)
                    .isEqualTo("Test")
                    .path("user.lastName")
                    .entity(String.class)
                    .isEqualTo("User");
        }

        @Test
        void searchUsers_privateProfile_returnsPartialUser() {
            HttpGraphQlTester targetTester =
                    authenticatedTester(TARGET_USER_ID + "-search", TARGET_USERNAME + "-search");
            provisionUser(targetTester);
            setTargetProfilePrivate(targetTester);

            HttpGraphQlTester viewerTester = authenticatedTester(VIEWER_USER_ID + "-search");
            provisionUser(viewerTester);

            viewerTester
                    .document("""
                            query {
                              searchUsers(input: { query: "%s" }, first: 10) {
                                edges {
                                  node {
                                    username
                                    displayName
                                    firstName
                                  }
                                }
                              }
                            }
                            """.formatted(TARGET_USERNAME + "-search"))
                    .execute()
                    .path("searchUsers.edges")
                    .entityList(Object.class)
                    .hasSize(1)
                    .path("searchUsers.edges[0].node.username")
                    .entity(String.class)
                    .isEqualTo(TARGET_USERNAME + "-search")
                    .path("searchUsers.edges[0].node.displayName")
                    .entity(String.class)
                    .isEqualTo(TARGET_USERNAME + "-search")
                    .path("searchUsers.edges[0].node.firstName")
                    .valueIsNull();
        }

        @Test
        void batchResolver_privateProfile_returnsPartialUser() {
            String privateUserId = VIEWER_USER_ID + "-batch";
            HttpGraphQlTester ownerTester = authenticatedTester(TARGET_USER_ID + "-batch");
            provisionUser(ownerTester);

            HttpGraphQlTester privateTester = authenticatedTester(privateUserId, privateUserId);
            provisionUser(privateTester);

            // Set the editor's profile to PRIVATE
            privateTester
                    .document("""
                            mutation {
                              updateUserPreferences(input: { profileVisibility: PRIVATE }) {
                                ... on UpdateUserPreferencesResponse {
                                  preferences { profileVisibility }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("updateUserPreferences.preferences.profileVisibility")
                    .entity(String.class)
                    .isEqualTo("PRIVATE");

            // Create a game and add the private user as editor
            String gameId = createTennisSinglesGameAndGetId(ownerTester);
            ownerTester
                    .document("""
                            mutation {
                              addGameEditor(input: { gameId: %s, userId: "%s" }) {
                                ... on AddGameEditorResponse {
                                  gameMember { id }
                                }
                              }
                            }
                            """.formatted(gameId, privateUserId))
                    .execute()
                    .path("addGameEditor.gameMember.id")
                    .hasValue();

            // Owner queries game members — the private editor appears as partial User
            // Owner is edges[0], editor (private) is edges[1] (members ordered by creation)
            ownerTester
                    .document("""
                            query {
                              game(id: %s) {
                                members(first: 10) {
                                  edges {
                                    node {
                                      user {
                                        id
                                        displayName
                                        firstName
                                      }
                                    }
                                  }
                                }
                              }
                            }
                            """.formatted(gameId))
                    .execute()
                    .path("game.members.edges[1].node.user.id")
                    .entity(String.class)
                    .isEqualTo(privateUserId)
                    .path("game.members.edges[1].node.user.displayName")
                    .entity(String.class)
                    .isEqualTo(privateUserId)
                    .path("game.members.edges[1].node.user.firstName")
                    .valueIsNull();
        }

        @Test
        void followFollowerFollowing_privateProfile_returnsPartialUser() {
            HttpGraphQlTester userATester = authenticatedTester(TARGET_USER_ID + "-fol", TARGET_USERNAME + "-fol");
            provisionUser(userATester);

            HttpGraphQlTester userBTester = authenticatedTester(VIEWER_USER_ID + "-fol");
            provisionUser(userBTester);

            HttpGraphQlTester userCTester = authenticatedTester("vis-third-fol");
            provisionUser(userCTester);

            // User B follows user A while still PUBLIC (instant follow)
            userBTester
                    .document("""
                            mutation {
                              followUser(input: { userId: "%s" }) {
                                ... on FollowUserResponse {
                                  user { id }
                                }
                              }
                            }
                            """.formatted(TARGET_USER_ID + "-fol"))
                    .execute()
                    .path("followUser.user.id")
                    .entity(String.class)
                    .isEqualTo(TARGET_USER_ID + "-fol");

            // User A sets profile PRIVATE after user B is already a follower
            setTargetProfilePrivate(userATester);

            // User C queries followers of user A — user B should appear (as full user),
            // and the following entry's "following" (user A) should appear as partial user
            userCTester
                    .document("""
                            query {
                              user(input: { id: "%s" }) {
                                followers(first: 10) {
                                  edges {
                                    node {
                                      follower {
                                        id
                                        displayName
                                        firstName
                                      }
                                      following {
                                        id
                                        displayName
                                        firstName
                                      }
                                    }
                                  }
                                }
                              }
                            }
                            """.formatted(TARGET_USER_ID + "-fol"))
                    .execute()
                    .path("user.followers.edges")
                    .entityList(Object.class)
                    .hasSize(1)
                    .path("user.followers.edges[0].node.follower.id")
                    .entity(String.class)
                    .isEqualTo(VIEWER_USER_ID + "-fol")
                    .path("user.followers.edges[0].node.following.id")
                    .entity(String.class)
                    .isEqualTo(TARGET_USER_ID + "-fol")
                    .path("user.followers.edges[0].node.following.displayName")
                    .entity(String.class)
                    .isEqualTo(TARGET_USERNAME + "-fol")
                    .path("user.followers.edges[0].node.following.firstName")
                    .valueIsNull();
        }
    }

    @Nested
    class UpdateUserPreferences {

        private static final String USER_ID = "user-prefs-update";

        @Test
        void updateUserPreferences_partialUpdate_changesOnlySpecifiedFields() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);
            provisionUser(tester);

            tester.document("""
                            mutation {
                              updateUserPreferences(input: {
                                measurementUnit: IMPERIAL
                                preferredSports: [BASKETBALL, TENNIS]
                              }) {
                                ... on UpdateUserPreferencesResponse {
                                  preferences {
                                    measurementUnit
                                    notificationsEnabled
                                    emailDigestFrequency
                                    profileVisibility
                                    showOnlineStatus
                                    showGameHistory
                                    showStatistics
                                    preferredSports
                                  }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("updateUserPreferences.preferences.measurementUnit")
                    .entity(String.class)
                    .isEqualTo("IMPERIAL")
                    .path("updateUserPreferences.preferences.notificationsEnabled")
                    .entity(Boolean.class)
                    .isEqualTo(true)
                    .path("updateUserPreferences.preferences.emailDigestFrequency")
                    .entity(String.class)
                    .isEqualTo("WEEKLY")
                    .path("updateUserPreferences.preferences.profileVisibility")
                    .entity(String.class)
                    .isEqualTo("PUBLIC")
                    .path("updateUserPreferences.preferences.showOnlineStatus")
                    .entity(Boolean.class)
                    .isEqualTo(true)
                    .path("updateUserPreferences.preferences.showGameHistory")
                    .entity(Boolean.class)
                    .isEqualTo(true)
                    .path("updateUserPreferences.preferences.showStatistics")
                    .entity(Boolean.class)
                    .isEqualTo(true)
                    .path("updateUserPreferences.preferences.preferredSports")
                    .entityList(String.class)
                    .satisfies(sports -> assertThat(sports).containsExactlyInAnyOrder("BASKETBALL", "TENNIS"));
        }
    }
}
