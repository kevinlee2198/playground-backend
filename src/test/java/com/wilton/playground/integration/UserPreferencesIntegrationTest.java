package com.wilton.playground.integration;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
                                  profileVisibility
                                  showGameHistory
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("me.preferences.profileVisibility")
                    .entity(String.class)
                    .isEqualTo("PUBLIC")
                    .path("me.preferences.showGameHistory")
                    .entity(Boolean.class)
                    .isEqualTo(true);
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
            Long targetInternalId = getCurrentUserId(targetTester);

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
                    .isEqualTo(String.valueOf(targetInternalId));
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
            Long targetInternalId = getCurrentUserId(targetTester);

            HttpGraphQlTester viewerTester = authenticatedTester(VIEWER_USER_ID);
            provisionUser(viewerTester);

            followUser(viewerTester, targetInternalId);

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
                    .isEqualTo(String.valueOf(targetInternalId));
        }

        @Test
        void privateUserVisibleToSelf() {
            HttpGraphQlTester targetTester = authenticatedTester(TARGET_USER_ID, TARGET_USERNAME);
            provisionUser(targetTester);
            Long targetInternalId = getCurrentUserId(targetTester);
            setTargetProfilePrivate(targetTester);

            targetTester
                    .document("""
                            query {
                              user(input: { id: "%s" }) {
                                id
                              }
                            }
                            """.formatted(targetInternalId))
                    .execute()
                    .path("user.id")
                    .entity(String.class)
                    .isEqualTo(String.valueOf(targetInternalId));
        }

        @Test
        void followerCanSeeFullProfile() {
            HttpGraphQlTester targetTester =
                    authenticatedTester(TARGET_USER_ID + "-follower", TARGET_USERNAME + "-follower");
            provisionUser(targetTester);
            Long targetInternalId = getCurrentUserId(targetTester);

            HttpGraphQlTester viewerTester = authenticatedTester(VIEWER_USER_ID + "-follower");
            provisionUser(viewerTester);

            followUser(viewerTester, targetInternalId);

            setTargetProfilePrivate(targetTester);

            viewerTester
                    .document("""
                            query {
                              user(input: { id: "%s" }) {
                                profileVisibility
                                firstName
                                lastName
                              }
                            }
                            """.formatted(targetInternalId))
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
            String privateKeycloakSub = VIEWER_USER_ID + "-batch";
            HttpGraphQlTester ownerTester = authenticatedTester(TARGET_USER_ID + "-batch");
            provisionUser(ownerTester);

            HttpGraphQlTester privateTester = authenticatedTester(privateKeycloakSub, privateKeycloakSub);
            provisionUser(privateTester);
            Long privateInternalId = getCurrentUserId(privateTester);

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

            String gameId = createTennisSinglesGameAndGetId(ownerTester);
            ownerTester
                    .document("""
                            mutation {
                              addGameEditor(input: { gameId: %s, userId: %d }) {
                                ... on AddGameEditorResponse {
                                  gameMember { id }
                                }
                              }
                            }
                            """.formatted(gameId, privateInternalId))
                    .execute()
                    .path("addGameEditor.gameMember.id")
                    .hasValue();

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
                    .isEqualTo(String.valueOf(privateInternalId))
                    .path("game.members.edges[1].node.user.displayName")
                    .entity(String.class)
                    .isEqualTo(privateKeycloakSub)
                    .path("game.members.edges[1].node.user.firstName")
                    .valueIsNull();
        }

        @Test
        void followFollowerFollowing_privateProfile_returnsPartialUser() {
            HttpGraphQlTester userATester = authenticatedTester(TARGET_USER_ID + "-fol", TARGET_USERNAME + "-fol");
            provisionUser(userATester);
            Long userAInternalId = getCurrentUserId(userATester);

            HttpGraphQlTester userBTester = authenticatedTester(VIEWER_USER_ID + "-fol");
            provisionUser(userBTester);
            Long userBInternalId = getCurrentUserId(userBTester);

            HttpGraphQlTester userCTester = authenticatedTester("vis-third-fol");
            provisionUser(userCTester);

            followUser(userBTester, userAInternalId);

            setTargetProfilePrivate(userATester);

            userCTester
                    .document("""
                            query {
                              user(input: { id: "%s" }) {
                                following(first: 10) {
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
                                        followers(first: 10) { edges { node { id } } }
                                      }
                                    }
                                  }
                                }
                              }
                            }
                            """.formatted(userBInternalId))
                    .execute()
                    .path("user.following.edges")
                    .entityList(Object.class)
                    .hasSize(1)
                    .path("user.following.edges[0].node.follower.id")
                    .entity(String.class)
                    .isEqualTo(String.valueOf(userBInternalId))
                    .path("user.following.edges[0].node.following.id")
                    .entity(String.class)
                    .isEqualTo(String.valueOf(userAInternalId))
                    .path("user.following.edges[0].node.following.displayName")
                    .entity(String.class)
                    .isEqualTo(TARGET_USERNAME + "-fol")
                    .path("user.following.edges[0].node.following.firstName")
                    .valueIsNull()
                    .path("user.following.edges[0].node.following.followers")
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
                              updateUserPreferences(input: { showGameHistory: false }) {
                                ... on UpdateUserPreferencesResponse {
                                  preferences {
                                    profileVisibility
                                    showGameHistory
                                  }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("updateUserPreferences.preferences.profileVisibility")
                    .entity(String.class)
                    .isEqualTo("PUBLIC")
                    .path("updateUserPreferences.preferences.showGameHistory")
                    .entity(Boolean.class)
                    .isEqualTo(false);
        }

        @ParameterizedTest
        @ValueSource(
                strings = {
                    "profileVisibility: PRIVATE, showGameHistory: null",
                    "profileVisibility: null, showGameHistory: false"
                })
        void clearingASettingThatCannotBeEmpty_isRefused_andTheOtherSettingIsUnchanged(String input) {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);
            provisionUser(tester);

            tester.document("""
                            mutation {
                              updateUserPreferences(input: { %s }) { __typename ... on RefusedError { reference } }
                            }
                            """.formatted(input))
                    .execute()
                    .path("updateUserPreferences.__typename")
                    .entity(String.class)
                    .isEqualTo("RefusedError")
                    .path("updateUserPreferences.reference")
                    .hasValue();

            tester.document("query { me { preferences { profileVisibility showGameHistory } } }")
                    .execute()
                    .path("me.preferences.profileVisibility")
                    .entity(String.class)
                    .isEqualTo("PUBLIC")
                    .path("me.preferences.showGameHistory")
                    .entity(Boolean.class)
                    .isEqualTo(true);
        }
    }
}
