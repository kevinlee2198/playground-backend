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
