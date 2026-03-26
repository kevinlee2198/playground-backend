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

            viewerTester.document("""
                            query {
                              user(input: { username: "vis-target" }) {
                                id
                              }
                            }
                            """).execute().path("user").valueIsNull();
        }

        @Test
        void privateUserVisibleToFollower() {
            HttpGraphQlTester targetTester = authenticatedTester(TARGET_USER_ID, TARGET_USERNAME);
            provisionUser(targetTester);
            setTargetProfilePrivate(targetTester);

            HttpGraphQlTester viewerTester = authenticatedTester(VIEWER_USER_ID);
            provisionUser(viewerTester);

            // Viewer follows target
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
