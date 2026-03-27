package com.wilton.playground.user.service;

import static com.wilton.playground.common.util.ArgumentValueUtil.callIfNotOmittedRejectNull;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.domain.ProfileVisibility;
import com.wilton.playground.user.domain.UserPreferences;
import com.wilton.playground.user.repository.FollowRepository;
import com.wilton.playground.user.repository.UserPreferencesRepository;
import com.wilton.playground.user.service.dto.UpdateUserPreferencesRequest;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserPreferencesService {

    private final UserPreferencesRepository userPreferencesRepository;
    private final FollowRepository followRepository;
    private final FollowRequestService followRequestService;

    @Autowired
    public UserPreferencesService(
            UserPreferencesRepository userPreferencesRepository,
            FollowRepository followRepository,
            @Lazy FollowRequestService followRequestService) {
        this.userPreferencesRepository = userPreferencesRepository;
        this.followRepository = followRepository;
        this.followRequestService = followRequestService;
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
        // Detect PRIVATE → PUBLIC transition before applying the update
        ProfileVisibility oldVisibility = preferences.getProfileVisibility();
        callIfNotOmittedRejectNull(
                request.getProfileVisibility(), preferences::setProfileVisibility, "profileVisibility");
        ProfileVisibility newVisibility = preferences.getProfileVisibility();

        if (oldVisibility == ProfileVisibility.PRIVATE && newVisibility == ProfileVisibility.PUBLIC) {
            followRequestService.bulkApprove(userId);
        }

        callIfNotOmittedRejectNull(request.getShowOnlineStatus(), preferences::setShowOnlineStatus, "showOnlineStatus");
        callIfNotOmittedRejectNull(request.getShowGameHistory(), preferences::setShowGameHistory, "showGameHistory");
        callIfNotOmittedRejectNull(request.getShowStatistics(), preferences::setShowStatistics, "showStatistics");
        callIfNotOmittedRejectNull(request.getPreferredSports(), preferences::setPreferredSports, "preferredSports");

        return userPreferencesRepository.save(preferences);
    }

    @Transactional(readOnly = true)
    public boolean isProfileVisibleTo(String targetUserId, PlaygroundPrincipal principal) {
        return isProfileVisibleTo(getByUserId(targetUserId), principal, targetUserId);
    }

    public boolean isProfileVisibleTo(UserPreferences prefs, PlaygroundPrincipal principal, String targetUserId) {
        if (prefs.getProfileVisibility() != ProfileVisibility.PRIVATE) {
            return true;
        }
        if (principal == null) {
            return false;
        }
        if (principal.id().equals(targetUserId)) {
            return true;
        }
        return followRepository.existsByFollowerIdAndFollowingId(principal.id(), targetUserId);
    }

    public void applyBatchMasking(Collection<UserGraphQLDto> dtos, PlaygroundPrincipal principal) {
        List<String> userIds = dtos.stream()
                .filter(Objects::nonNull)
                .map(UserGraphQLDto::getId)
                .filter(Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());

        if (userIds.isEmpty()) {
            return;
        }

        Map<String, UserPreferences> prefsById = new HashMap<>();
        for (UserPreferences prefs : userPreferencesRepository.findByPlaygroundUserIdIn(userIds)) {
            prefsById.put(prefs.getPlaygroundUser().getId(), prefs);
        }
        for (UserGraphQLDto dto : dtos) {
            if (dto == null) {
                continue;
            }
            UserPreferences prefs = prefsById.get(dto.getId());
            if (prefs != null && !isProfileVisibleTo(prefs, principal, dto.getId())) {
                applyPartialUserMasking(dto);
            }
        }
    }

    public static void applyPartialUserMasking(UserGraphQLDto dto) {
        dto.setFirstName(null);
        dto.setLastName(null);
        dto.setBiography(null);
    }
}
