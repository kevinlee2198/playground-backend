package com.wilton.playground.user.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.core.service.PlayerService;
import com.wilton.playground.user.controller.dto.UserPreferencesGraphQLDto;
import com.wilton.playground.user.domain.EmailDigestFrequency;
import com.wilton.playground.user.domain.MeasurementUnit;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.domain.ProfileVisibility;
import com.wilton.playground.user.domain.UserPreferences;
import com.wilton.playground.user.repository.FollowRepository;
import com.wilton.playground.user.repository.UserPreferencesRepository;
import com.wilton.playground.user.service.PlaygroundUserService;
import com.wilton.playground.user.service.UserPreferencesService;
import com.wilton.playground.user.service.dto.UpdateUserPreferencesRequest;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest({UserPreferencesController.class, UserController.class})
class UserPreferencesControllerGraphQlTest extends AbstractGraphQlTest {

    @MockitoBean
    private UserPreferencesService userPreferencesService;

    @MockitoBean
    private PlaygroundUserService playgroundUserService;

    @MockitoBean
    private PlayerService playerService;

    @MockitoBean
    private ConversionService conversionService;

    @MockitoBean
    private UserPreferencesRepository userPreferencesRepository;

    @MockitoBean
    private FollowRepository followRepository;

    // =========================================================================
    // Helpers
    // =========================================================================

    private PlaygroundUser buildUser(String id, String username) {
        PlaygroundUser user = new PlaygroundUser();
        user.setId(id);
        user.setUsername(username);
        user.setFirstName("Test");
        user.setLastName("User");
        user.setDisplayName("Test User");
        return user;
    }

    // =========================================================================
    // SchemaMapping: CurrentUser.preferences
    // =========================================================================

    @Nested
    class Preferences {

        @Test
        void resolvesPreferencesOnCurrentUser() {
            var principal = createPrincipal("user-1");
            setAuthentication(principal);

            PlaygroundUser user = new PlaygroundUser();
            user.setId("user-1");
            user.setUsername("testuser");

            UserPreferences prefs = new UserPreferences();
            prefs.setId(1L);
            prefs.setMeasurementUnit(MeasurementUnit.METRIC);
            prefs.setNotificationsEnabled(true);
            prefs.setEmailDigestFrequency(EmailDigestFrequency.WEEKLY);
            prefs.setProfileVisibility(ProfileVisibility.PUBLIC);
            prefs.setShowOnlineStatus(true);
            prefs.setShowGameHistory(true);
            prefs.setShowStatistics(true);

            UserPreferencesGraphQLDto prefsDto = new UserPreferencesGraphQLDto();
            prefsDto.setId(1L);
            prefsDto.setMeasurementUnit(MeasurementUnit.METRIC);
            prefsDto.setNotificationsEnabled(true);
            prefsDto.setEmailDigestFrequency(EmailDigestFrequency.WEEKLY);
            prefsDto.setProfileVisibility(ProfileVisibility.PUBLIC);
            prefsDto.setShowOnlineStatus(true);
            prefsDto.setShowGameHistory(true);
            prefsDto.setShowStatistics(true);
            prefsDto.setPreferredSports(List.of());

            when(playgroundUserService.getUserStrict(eq("user-1"), eq(principal)))
                    .thenReturn(user);
            when(userPreferencesService.getByUserId(eq("user-1"))).thenReturn(prefs);
            when(conversionService.convert(prefs, UserPreferencesGraphQLDto.class))
                    .thenReturn(prefsDto);

            graphQlTester
                    .document("""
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
                    .isEqualTo(true);
        }
    }

    // =========================================================================
    // Mutation: updateUserPreferences
    // =========================================================================

    @Nested
    class UpdateUserPreferences {

        @Test
        void updatesPreferences() {
            var principal = createPrincipal("user-1");
            setAuthentication(principal);

            UserPreferences updatedPrefs = new UserPreferences();
            updatedPrefs.setId(1L);
            updatedPrefs.setMeasurementUnit(MeasurementUnit.IMPERIAL);
            updatedPrefs.setNotificationsEnabled(false);
            updatedPrefs.setEmailDigestFrequency(EmailDigestFrequency.DAILY);
            updatedPrefs.setProfileVisibility(ProfileVisibility.PRIVATE);
            updatedPrefs.setShowOnlineStatus(false);
            updatedPrefs.setShowGameHistory(false);
            updatedPrefs.setShowStatistics(false);

            UserPreferencesGraphQLDto updatedDto = new UserPreferencesGraphQLDto();
            updatedDto.setId(1L);
            updatedDto.setMeasurementUnit(MeasurementUnit.IMPERIAL);
            updatedDto.setNotificationsEnabled(false);
            updatedDto.setEmailDigestFrequency(EmailDigestFrequency.DAILY);
            updatedDto.setProfileVisibility(ProfileVisibility.PRIVATE);
            updatedDto.setShowOnlineStatus(false);
            updatedDto.setShowGameHistory(false);
            updatedDto.setShowStatistics(false);
            updatedDto.setPreferredSports(List.of());

            when(conversionService.convert(any(), eq(UpdateUserPreferencesRequest.class)))
                    .thenReturn(new UpdateUserPreferencesRequest());
            when(userPreferencesService.updatePreferences(eq("user-1"), any())).thenReturn(updatedPrefs);
            when(conversionService.convert(updatedPrefs, UserPreferencesGraphQLDto.class))
                    .thenReturn(updatedDto);

            graphQlTester
                    .document("""
                            mutation {
                              updateUserPreferences(input: {
                                measurementUnit: IMPERIAL
                                notificationsEnabled: false
                                emailDigestFrequency: DAILY
                                profileVisibility: PRIVATE
                                showOnlineStatus: false
                                showGameHistory: false
                                showStatistics: false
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
                    .isEqualTo(false)
                    .path("updateUserPreferences.preferences.emailDigestFrequency")
                    .entity(String.class)
                    .isEqualTo("DAILY")
                    .path("updateUserPreferences.preferences.profileVisibility")
                    .entity(String.class)
                    .isEqualTo("PRIVATE");
        }

        @Test
        void requiresAuthentication() {
            graphQlTester.document("""
                            mutation {
                              updateUserPreferences(input: {
                                notificationsEnabled: false
                              }) {
                                ... on UpdateUserPreferencesResponse {
                                  preferences {
                                    notificationsEnabled
                                  }
                                }
                              }
                            }
                            """).execute().errors().satisfy(errors -> {
                assertThat(errors).isNotEmpty();
            });
        }
    }

    // =========================================================================
    // BatchMapping: CurrentUser.profileVisibility
    // =========================================================================

    @Nested
    class CurrentUserProfileVisibility {

        @Test
        void profileVisibility_returnsVisibilityForCurrentUser() {
            var principal = createPrincipal("user-1");
            setAuthentication(principal);

            PlaygroundUser user = buildUser("user-1", "testuser");
            when(playgroundUserService.getUserStrict(eq("user-1"), eq(principal)))
                    .thenReturn(user);

            UserPreferences prefs = new UserPreferences();
            prefs.setProfileVisibility(ProfileVisibility.PRIVATE);
            prefs.setPlaygroundUser(user);
            when(userPreferencesRepository.findByPlaygroundUserIdIn(Set.of("user-1")))
                    .thenReturn(List.of(prefs));

            graphQlTester
                    .document("""
                            query {
                              me {
                                id
                                profileVisibility
                              }
                            }
                            """)
                    .execute()
                    .path("me.id")
                    .entity(String.class)
                    .isEqualTo("user-1")
                    .path("me.profileVisibility")
                    .entity(String.class)
                    .isEqualTo("PRIVATE");
        }

        @Test
        void profileVisibility_defaultsToPublicWhenNoPreferences() {
            var principal = createPrincipal("user-1");
            setAuthentication(principal);

            PlaygroundUser user = buildUser("user-1", "testuser");
            when(playgroundUserService.getUserStrict(eq("user-1"), eq(principal)))
                    .thenReturn(user);
            when(userPreferencesRepository.findByPlaygroundUserIdIn(Set.of("user-1")))
                    .thenReturn(List.of());

            graphQlTester
                    .document("""
                            query {
                              me {
                                id
                                profileVisibility
                              }
                            }
                            """)
                    .execute()
                    .path("me.profileVisibility")
                    .entity(String.class)
                    .isEqualTo("PUBLIC");
        }
    }
}
