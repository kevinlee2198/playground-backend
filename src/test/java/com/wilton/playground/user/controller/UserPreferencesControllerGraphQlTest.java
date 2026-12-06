package com.wilton.playground.user.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.InvalidInputException;
import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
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
import java.time.LocalDate;
import java.time.Period;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.core.convert.ConversionService;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest({UserPreferencesController.class, UserController.class})
class UserPreferencesControllerGraphQlTest extends AbstractGraphQlTest {

    @MockitoBean
    private UserPreferencesService userPreferencesService;

    @MockitoBean
    private PlaygroundUserService playgroundUserService;

    @MockitoBean
    private ConversionService conversionService;

    @MockitoBean
    private UserPreferencesRepository userPreferencesRepository;

    @MockitoBean
    private FollowRepository followRepository;

    private PlaygroundUser buildUser(Long id, String username) {
        PlaygroundUser user = new PlaygroundUser();
        user.setId(id);
        user.setUsername(username);
        user.setFirstName("Test");
        user.setLastName("User");
        user.setDisplayName("Test User");
        return user;
    }

    @Nested
    class Preferences {

        @Test
        void resolvesPreferencesOnCurrentUser() {
            var principal = TestConstants.principal(1L);
            setAuthentication(principal);

            PlaygroundUser user = new PlaygroundUser();
            user.setId(1L);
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

            when(playgroundUserService.getUserStrict(eq(1L), eq(principal))).thenReturn(user);
            when(userPreferencesService.getByUserId(eq(1L))).thenReturn(prefs);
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

    @Nested
    class UpdateUserPreferences {

        @Test
        void updatesPreferences() {
            var principal = TestConstants.principal(1L);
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
            when(userPreferencesService.updatePreferences(eq(1L), any())).thenReturn(updatedPrefs);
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
        void updateUserPreferences_explicitNull_returnsInvalidInputError() {
            setAuthentication(TestConstants.principal(1L));
            when(conversionService.convert(any(), eq(UpdateUserPreferencesRequest.class)))
                    .thenThrow(new InvalidInputException("showGameHistory", "NULL_NOT_ALLOWED"));

            graphQlTester
                    .document("""
                            mutation {
                              updateUserPreferences(input: { showGameHistory: null }) {
                                __typename
                                ... on InvalidInputError { message field code }
                              }
                            }
                            """)
                    .execute()
                    .path("updateUserPreferences.__typename")
                    .entity(String.class)
                    .isEqualTo("InvalidInputError")
                    .path("updateUserPreferences.field")
                    .entity(String.class)
                    .isEqualTo("showGameHistory")
                    .path("updateUserPreferences.code")
                    .entity(String.class)
                    .isEqualTo("NULL_NOT_ALLOWED")
                    .path("updateUserPreferences.message")
                    .entity(String.class)
                    .isEqualTo("This field cannot be cleared.");
        }

        @Test
        void updateUserPreferences_errorFragmentSelectionValidates() {
            setAuthentication(TestConstants.principal(1L));
            when(conversionService.convert(any(), eq(UpdateUserPreferencesRequest.class)))
                    .thenThrow(new InvalidInputException("showGameHistory", "NULL_NOT_ALLOWED"));

            graphQlTester
                    .document("""
                            mutation {
                              updateUserPreferences(input: { showGameHistory: null }) {
                                ... on UpdateUserPreferencesResponse { preferences { id } }
                                ... on Error { message }
                              }
                            }
                            """)
                    .execute()
                    .errors()
                    .verify()
                    .path("updateUserPreferences.message")
                    .entity(String.class)
                    .isEqualTo("This field cannot be cleared.");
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

    @Nested
    class CurrentUserProfileVisibility {

        @Test
        void profileVisibility_returnsVisibilityForCurrentUser() {
            var principal = TestConstants.principal(1L);
            setAuthentication(principal);

            PlaygroundUser user = buildUser(1L, "testuser");
            when(playgroundUserService.getUserStrict(eq(1L), eq(principal))).thenReturn(user);

            UserPreferences prefs = new UserPreferences();
            prefs.setProfileVisibility(ProfileVisibility.PRIVATE);
            prefs.setPlaygroundUser(user);
            when(userPreferencesRepository.findByPlaygroundUser_IdIn(Set.of(1L)))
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
                    .isEqualTo("1")
                    .path("me.profileVisibility")
                    .entity(String.class)
                    .isEqualTo("PRIVATE");
        }

        @Test
        void profileVisibility_defaultsToPublicWhenNoPreferences() {
            var principal = TestConstants.principal(1L);
            setAuthentication(principal);

            PlaygroundUser user = buildUser(1L, "testuser");
            when(playgroundUserService.getUserStrict(eq(1L), eq(principal))).thenReturn(user);
            when(userPreferencesRepository.findByPlaygroundUser_IdIn(Set.of(1L)))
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

    @Nested
    class UserGameHistoryVisible {

        private static final Long TARGET_ID = 2L;
        private static final String TARGET_USERNAME = "target";

        private void stubTargetUser() {
            PlaygroundUser user = buildUser(TARGET_ID, TARGET_USERNAME);
            UserGraphQLDto dto = new UserGraphQLDto();
            dto.setId(TARGET_ID);
            dto.setUsername(TARGET_USERNAME);
            dto.setDisplayName("Test User");
            when(playgroundUserService.getUserByUsernameStrict(eq(TARGET_USERNAME), any()))
                    .thenReturn(user);
            when(conversionService.convert(user, UserGraphQLDto.class)).thenReturn(dto);
        }

        private Boolean queryGameHistoryVisible() {
            return graphQlTester
                    .document("""
                            query {
                              user(input: { username: "%s" }) {
                                gameHistoryVisible
                              }
                            }
                            """.formatted(TARGET_USERNAME))
                    .execute()
                    .path("user.gameHistoryVisible")
                    .entity(Boolean.class)
                    .get();
        }

        @Test
        void gameHistoryVisible_resolvesFromTheService() {
            var principal = TestConstants.principal(1L);
            setAuthentication(principal);
            stubNoBlockedUsers(1L);
            stubTargetUser();

            when(userPreferencesService.filterGameHistoryVisible(anyCollection(), any()))
                    .thenReturn(Set.of());
            assertThat(queryGameHistoryVisible()).isFalse();

            when(userPreferencesService.filterGameHistoryVisible(anyCollection(), any()))
                    .thenReturn(Set.of(TARGET_ID));
            assertThat(queryGameHistoryVisible()).isTrue();

            verify(userPreferencesService, times(2)).filterGameHistoryVisible(eq(Set.of(TARGET_ID)), eq(principal));
        }

        @Test
        void gameHistoryVisible_anonymous_passesNoViewer() {
            SecurityContextHolder.getContext()
                    .setAuthentication(new AnonymousAuthenticationToken(
                            "anonymous", "anonymousUser", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));
            stubTargetUser();
            when(userPreferencesService.filterGameHistoryVisible(anyCollection(), any()))
                    .thenReturn(Set.of(TARGET_ID));

            assertThat(queryGameHistoryVisible()).isTrue();

            verify(userPreferencesService).filterGameHistoryVisible(anyCollection(), isNull());
        }
    }

    @Nested
    class UserAthleticProfile {

        private static final Long TARGET_ID = 2L;
        private static final String TARGET_USERNAME = "target";
        private static final LocalDate BIRTH_DATE = LocalDate.of(1990, 5, 15);

        private void stubTargetUser() {
            PlaygroundUser user = buildUser(TARGET_ID, TARGET_USERNAME);
            UserGraphQLDto dto = new UserGraphQLDto();
            dto.setId(TARGET_ID);
            dto.setUsername(TARGET_USERNAME);
            dto.setDisplayName("Test User");
            dto.setBirthDate(BIRTH_DATE);
            dto.setHeight(180.5f);
            dto.setWeight(75.25f);
            when(playgroundUserService.getUserByUsernameStrict(eq(TARGET_USERNAME), any()))
                    .thenReturn(user);
            when(conversionService.convert(user, UserGraphQLDto.class)).thenReturn(dto);
        }

        private Map<String, Object> queryAthleticFields() {
            return graphQlTester
                    .document("""
                            query {
                              user(input: { username: "%s" }) { birthDate age height weight }
                            }
                            """.formatted(TARGET_USERNAME))
                    .execute()
                    .path("user")
                    .entity(new ParameterizedTypeReference<Map<String, Object>>() {})
                    .get();
        }

        @Test
        void visible_returnsAllFour_fromOneLookup() {
            var principal = TestConstants.principal(1L);
            setAuthentication(principal);
            stubNoBlockedUsers(1L);
            stubTargetUser();
            when(userPreferencesService.filterAthleticProfileVisible(anyCollection(), any()))
                    .thenReturn(Set.of(TARGET_ID));

            Map<String, Object> fields = queryAthleticFields();

            assertThat(fields)
                    .containsEntry("birthDate", BIRTH_DATE.toString())
                    .containsEntry(
                            "age", Period.between(BIRTH_DATE, LocalDate.now()).getYears())
                    .containsEntry("height", 180.5)
                    .containsEntry("weight", 75.25);
            verify(userPreferencesService).filterAthleticProfileVisible(eq(Set.of(TARGET_ID)), eq(principal));
        }

        @Test
        void hidden_returnsAllFourNull() {
            var principal = TestConstants.principal(1L);
            setAuthentication(principal);
            stubNoBlockedUsers(1L);
            stubTargetUser();
            when(userPreferencesService.filterAthleticProfileVisible(anyCollection(), any()))
                    .thenReturn(Set.of());

            assertThat(queryAthleticFields())
                    .containsEntry("birthDate", null)
                    .containsEntry("age", null)
                    .containsEntry("height", null)
                    .containsEntry("weight", null);
        }

        @Test
        void anonymous_passesNoViewer() {
            SecurityContextHolder.getContext()
                    .setAuthentication(new AnonymousAuthenticationToken(
                            "anonymous", "anonymousUser", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));
            stubTargetUser();
            when(userPreferencesService.filterAthleticProfileVisible(anyCollection(), any()))
                    .thenReturn(Set.of());

            assertThat(queryAthleticFields()).containsEntry("birthDate", null);

            verify(userPreferencesService).filterAthleticProfileVisible(anyCollection(), isNull());
        }
    }

    @Nested
    class UserProfileFields {

        private static final Long TARGET_ID = 2L;
        private static final String TARGET_USERNAME = "target";
        private static final LocalDate BIRTH_DATE = LocalDate.of(1990, 5, 15);

        private UserGraphQLDto stubTargetUser() {
            PlaygroundUser user = buildUser(TARGET_ID, TARGET_USERNAME);
            UserGraphQLDto dto = new UserGraphQLDto();
            dto.setId(TARGET_ID);
            dto.setUsername(TARGET_USERNAME);
            dto.setFirstName("Alice");
            dto.setLastName("Smith");
            dto.setDisplayName("Alice Smith");
            dto.setBiography("A biography");
            dto.setBirthDate(BIRTH_DATE);
            dto.setHeight(180.5f);
            dto.setWeight(75.25f);
            when(playgroundUserService.getUserByUsernameStrict(eq(TARGET_USERNAME), any()))
                    .thenReturn(user);
            when(conversionService.convert(user, UserGraphQLDto.class)).thenReturn(dto);
            return dto;
        }

        private Map<String, Object> queryUser(String fields) {
            return graphQlTester
                    .document("""
                            query {
                              user(input: { username: "%s" }) { %s }
                            }
                            """.formatted(TARGET_USERNAME, fields))
                    .execute()
                    .path("user")
                    .entity(new ParameterizedTypeReference<Map<String, Object>>() {})
                    .get();
        }

        @Test
        void visible_returnsAllThree_fromOneLookup() {
            var principal = TestConstants.principal(1L);
            setAuthentication(principal);
            stubNoBlockedUsers(1L);
            stubTargetUser();
            when(userPreferencesService.filterProfileVisible(anyCollection(), any()))
                    .thenReturn(Set.of(TARGET_ID));

            assertThat(queryUser("firstName lastName biography displayName"))
                    .containsEntry("firstName", "Alice")
                    .containsEntry("lastName", "Smith")
                    .containsEntry("biography", "A biography")
                    .containsEntry("displayName", "Alice Smith");
            verify(userPreferencesService).filterProfileVisible(eq(Set.of(TARGET_ID)), eq(principal));
        }

        @Test
        void hidden_returnsAllThreeNull_keepsDisplayName() {
            var principal = TestConstants.principal(1L);
            setAuthentication(principal);
            stubNoBlockedUsers(1L);
            stubTargetUser();
            when(userPreferencesService.filterProfileVisible(anyCollection(), any()))
                    .thenReturn(Set.of());

            assertThat(queryUser("firstName lastName biography displayName"))
                    .containsEntry("firstName", null)
                    .containsEntry("lastName", null)
                    .containsEntry("biography", null)
                    .containsEntry("displayName", "Alice Smith");
        }

        @Test
        void allSevenFields_runEachLookupOnce() {
            var principal = TestConstants.principal(1L);
            setAuthentication(principal);
            stubNoBlockedUsers(1L);
            stubTargetUser();
            when(userPreferencesService.filterProfileVisible(anyCollection(), any()))
                    .thenReturn(Set.of(TARGET_ID));
            when(userPreferencesService.filterAthleticProfileVisible(anyCollection(), any()))
                    .thenReturn(Set.of());

            assertThat(queryUser("firstName lastName biography birthDate age height weight"))
                    .containsEntry("firstName", "Alice")
                    .containsEntry("biography", "A biography")
                    .containsEntry("birthDate", null)
                    .containsEntry("age", null);
            verify(userPreferencesService, times(1)).filterProfileVisible(anyCollection(), any());
            verify(userPreferencesService, times(1)).filterAthleticProfileVisible(anyCollection(), any());
        }

        @Test
        void anonymous_passesNoViewer() {
            SecurityContextHolder.getContext()
                    .setAuthentication(new AnonymousAuthenticationToken(
                            "anonymous", "anonymousUser", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));
            stubTargetUser();
            when(userPreferencesService.filterProfileVisible(anyCollection(), any()))
                    .thenReturn(Set.of());

            assertThat(queryUser("firstName")).containsEntry("firstName", null);

            verify(userPreferencesService).filterProfileVisible(anyCollection(), isNull());
        }

        @Test
        void userWithoutAnId_hidesAllSeven_andNeverAsksAboutANullId() {
            var principal = TestConstants.principal(1L);
            setAuthentication(principal);
            stubNoBlockedUsers(1L);
            stubTargetUser().setId(null);
            when(userPreferencesService.filterProfileVisible(anyCollection(), any()))
                    .thenAnswer(invocation -> new HashSet<>(invocation.<Collection<Long>>getArgument(0)));
            when(userPreferencesService.filterAthleticProfileVisible(anyCollection(), any()))
                    .thenAnswer(invocation -> new HashSet<>(invocation.<Collection<Long>>getArgument(0)));

            assertThat(queryUser("firstName lastName biography birthDate age height weight"))
                    .containsEntry("firstName", null)
                    .containsEntry("lastName", null)
                    .containsEntry("biography", null)
                    .containsEntry("birthDate", null)
                    .containsEntry("age", null)
                    .containsEntry("height", null)
                    .containsEntry("weight", null);
            verify(userPreferencesService, never())
                    .filterProfileVisible(argThat(ids -> ids.stream().anyMatch(Objects::isNull)), any());
            verify(userPreferencesService, never())
                    .filterAthleticProfileVisible(argThat(ids -> ids.stream().anyMatch(Objects::isNull)), any());
        }
    }
}
