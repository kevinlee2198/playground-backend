package com.wilton.playground.user.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.core.SportType;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.user.domain.MeasurementUnit;
import com.wilton.playground.user.domain.UserPreferences;
import com.wilton.playground.user.repository.UserPreferencesRepository;
import com.wilton.playground.user.service.dto.UpdateUserPreferencesRequest;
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

    private UserPreferencesService userPreferencesService;

    @Mock
    private UserPreferencesRepository userPreferencesRepository;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        userPreferencesService = new UserPreferencesService(userPreferencesRepository);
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
    }
}
