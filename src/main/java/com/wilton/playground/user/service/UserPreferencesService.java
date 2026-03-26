package com.wilton.playground.user.service;

import static com.wilton.playground.common.util.ArgumentValueUtil.callIfNotOmitted;
import static com.wilton.playground.common.util.ArgumentValueUtil.callIfNotOmittedRejectNull;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.user.domain.UserPreferences;
import com.wilton.playground.user.repository.UserPreferencesRepository;
import com.wilton.playground.user.service.dto.UpdateUserPreferencesRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserPreferencesService {

    private final UserPreferencesRepository userPreferencesRepository;

    @Autowired
    public UserPreferencesService(UserPreferencesRepository userPreferencesRepository) {
        this.userPreferencesRepository = userPreferencesRepository;
    }

    @Transactional(readOnly = true)
    public UserPreferences getByUserId(String userId) {
        return userPreferencesRepository
                .findByPlaygroundUserId(userId)
                .orElseThrow(() -> new ResourceNotFoundException("UserPreferences", "userId", userId));
    }

    @Transactional
    public UserPreferences updatePreferences(String userId, UpdateUserPreferencesRequest request) {
        UserPreferences preferences = userPreferencesRepository
                .findByPlaygroundUserId(userId)
                .orElseThrow(() -> new ResourceNotFoundException("UserPreferences", "userId", userId));

        callIfNotOmittedRejectNull(request.getMeasurementUnit(), preferences::setMeasurementUnit, "measurementUnit");
        callIfNotOmittedRejectNull(
                request.getNotificationsEnabled(), preferences::setNotificationsEnabled, "notificationsEnabled");
        callIfNotOmittedRejectNull(
                request.getEmailDigestFrequency(), preferences::setEmailDigestFrequency, "emailDigestFrequency");
        callIfNotOmittedRejectNull(
                request.getProfileVisibility(), preferences::setProfileVisibility, "profileVisibility");
        callIfNotOmittedRejectNull(request.getShowOnlineStatus(), preferences::setShowOnlineStatus, "showOnlineStatus");
        callIfNotOmittedRejectNull(request.getShowGameHistory(), preferences::setShowGameHistory, "showGameHistory");
        callIfNotOmittedRejectNull(request.getShowStatistics(), preferences::setShowStatistics, "showStatistics");
        callIfNotOmitted(request.getPreferredSports(), preferences::setPreferredSports);

        return userPreferencesRepository.save(preferences);
    }
}
