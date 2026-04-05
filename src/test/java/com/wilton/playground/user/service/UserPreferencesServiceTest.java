package com.wilton.playground.user.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.user.domain.MeasurementUnit;
import com.wilton.playground.user.domain.ProfileVisibility;
import com.wilton.playground.user.domain.UserPreferences;
import com.wilton.playground.user.repository.FollowRepository;
import com.wilton.playground.user.repository.UserPreferencesRepository;
import com.wilton.playground.user.service.dto.UpdateUserPreferencesRequest;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.graphql.data.ArgumentValue;

class UserPreferencesServiceTest {

    private static final String USER_ID = "user-123";
    private static final String VIEWER_ID = "viewer-456";

    private UserPreferencesService userPreferencesService;

    @Mock
    private UserPreferencesRepository userPreferencesRepository;

    @Mock
    private FollowRepository followRepository;

    @Mock
    private BulkFollowPublisher bulkFollowPublisher;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        userPreferencesService =
                new UserPreferencesService(userPreferencesRepository, followRepository, bulkFollowPublisher);
    }

    private PlaygroundPrincipal principal(String id) {
        return new PlaygroundPrincipal(id, "user", "user@example.com", "First", "Last", "Display", Set.of(), Locale.US);
    }

    private UserPreferences defaultPreferences() {
        UserPreferences preferences = new UserPreferences();
        preferences.setMeasurementUnit(MeasurementUnit.METRIC);
        preferences.setNotificationsEnabled(true);
        preferences.setShowOnlineStatus(true);
        preferences.setShowGameHistory(true);
        preferences.setShowStatistics(true);
        return preferences;
    }

    @Nested
    class GetByUserId {

        @Test
        void returnsPreferencesWhenFound() {
            UserPreferences preferences = defaultPreferences();
            when(userPreferencesRepository.findByPlaygroundUserId(USER_ID)).thenReturn(Optional.of(preferences));

            UserPreferences result = userPreferencesService.getByUserId(USER_ID);

            assertThat(result).isSameAs(preferences);
        }

        @Test
        void throwsResourceNotFoundExceptionWhenNotFound() {
            when(userPreferencesRepository.findByPlaygroundUserId(USER_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> userPreferencesService.getByUserId(USER_ID))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessageContaining(USER_ID);
        }
    }

    @Nested
    class UpdatePreferences {

        @Test
        void appliesOnlyProvidedFields() {
            UserPreferences preferences = defaultPreferences();
            when(userPreferencesRepository.findByPlaygroundUserId(USER_ID)).thenReturn(Optional.of(preferences));
            when(userPreferencesRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

            UpdateUserPreferencesRequest request = new UpdateUserPreferencesRequest();
            request.setMeasurementUnit(ArgumentValue.ofNullable(MeasurementUnit.IMPERIAL));

            UserPreferences result = userPreferencesService.updatePreferences(USER_ID, request);

            assertThat(result.getMeasurementUnit()).isEqualTo(MeasurementUnit.IMPERIAL);
            assertThat(result.isNotificationsEnabled()).isTrue();
            assertThat(result.isShowOnlineStatus()).isTrue();
            assertThat(result.isShowGameHistory()).isTrue();
            assertThat(result.isShowStatistics()).isTrue();
            verify(userPreferencesRepository).save(preferences);
        }

        @Test
        void updatesPreferredSports() {
            UserPreferences preferences = defaultPreferences();
            when(userPreferencesRepository.findByPlaygroundUserId(USER_ID)).thenReturn(Optional.of(preferences));
            when(userPreferencesRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

            Set<SportType> sports = Set.of(SportType.BASKETBALL, SportType.TENNIS);
            UpdateUserPreferencesRequest request = new UpdateUserPreferencesRequest();
            request.setPreferredSports(ArgumentValue.ofNullable(sports));

            UserPreferences result = userPreferencesService.updatePreferences(USER_ID, request);

            assertThat(result.getPreferredSports()).containsExactlyInAnyOrder(SportType.BASKETBALL, SportType.TENNIS);
            verify(userPreferencesRepository).save(preferences);
        }

        @Test
        void throwsResourceNotFoundExceptionWhenNotFound() {
            when(userPreferencesRepository.findByPlaygroundUserId(USER_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(
                            () -> userPreferencesService.updatePreferences(USER_ID, new UpdateUserPreferencesRequest()))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessageContaining(USER_ID);
        }

        @Test
        void callsBulkApproveWhenVisibilityChangesFromPrivateToPublic() {
            UserPreferences preferences = defaultPreferences();
            preferences.setProfileVisibility(ProfileVisibility.PRIVATE);
            when(userPreferencesRepository.findByPlaygroundUserId(USER_ID)).thenReturn(Optional.of(preferences));
            when(userPreferencesRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

            UpdateUserPreferencesRequest request = new UpdateUserPreferencesRequest();
            request.setProfileVisibility(ArgumentValue.ofNullable(ProfileVisibility.PUBLIC));

            userPreferencesService.updatePreferences(USER_ID, request);

            verify(bulkFollowPublisher).acceptAllFollowRequests(USER_ID);
        }

        @Test
        void doesNotCallBulkApproveWhenVisibilityRemainsPublic() {
            UserPreferences preferences = defaultPreferences();
            preferences.setProfileVisibility(ProfileVisibility.PUBLIC);
            when(userPreferencesRepository.findByPlaygroundUserId(USER_ID)).thenReturn(Optional.of(preferences));
            when(userPreferencesRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

            UpdateUserPreferencesRequest request = new UpdateUserPreferencesRequest();
            request.setProfileVisibility(ArgumentValue.ofNullable(ProfileVisibility.PUBLIC));

            userPreferencesService.updatePreferences(USER_ID, request);

            verify(bulkFollowPublisher, never()).acceptAllFollowRequests(any());
        }
    }

    @Nested
    class IsProfileVisibleTo {

        private UserPreferences prefsWithVisibility(ProfileVisibility visibility) {
            UserPreferences prefs = defaultPreferences();
            prefs.setProfileVisibility(visibility);
            return prefs;
        }

        @Test
        void publicProfileVisibleToAnonymous() {
            UserPreferences prefs = prefsWithVisibility(ProfileVisibility.PUBLIC);

            boolean result = userPreferencesService.isProfileVisibleTo(prefs, null, USER_ID);

            assertThat(result).isTrue();
        }

        @Test
        void publicProfileVisibleToAnyone() {
            UserPreferences prefs = prefsWithVisibility(ProfileVisibility.PUBLIC);

            boolean result = userPreferencesService.isProfileVisibleTo(prefs, principal(VIEWER_ID), USER_ID);

            assertThat(result).isTrue();
        }

        @Test
        void privateProfileNotVisibleToAnonymous() {
            UserPreferences prefs = prefsWithVisibility(ProfileVisibility.PRIVATE);

            boolean result = userPreferencesService.isProfileVisibleTo(prefs, null, USER_ID);

            assertThat(result).isFalse();
        }

        @Test
        void privateProfileVisibleToSelf() {
            UserPreferences prefs = prefsWithVisibility(ProfileVisibility.PRIVATE);

            boolean result = userPreferencesService.isProfileVisibleTo(prefs, principal(USER_ID), USER_ID);

            assertThat(result).isTrue();
        }

        @Test
        void privateProfileVisibleToFollower() {
            UserPreferences prefs = prefsWithVisibility(ProfileVisibility.PRIVATE);
            when(followRepository.existsByFollowerIdAndFollowingId(VIEWER_ID, USER_ID))
                    .thenReturn(true);

            boolean result = userPreferencesService.isProfileVisibleTo(prefs, principal(VIEWER_ID), USER_ID);

            assertThat(result).isTrue();
        }

        @Test
        void privateProfileNotVisibleToNonFollower() {
            UserPreferences prefs = prefsWithVisibility(ProfileVisibility.PRIVATE);
            when(followRepository.existsByFollowerIdAndFollowingId(VIEWER_ID, USER_ID))
                    .thenReturn(false);

            boolean result = userPreferencesService.isProfileVisibleTo(prefs, principal(VIEWER_ID), USER_ID);

            assertThat(result).isFalse();
        }
    }
}
