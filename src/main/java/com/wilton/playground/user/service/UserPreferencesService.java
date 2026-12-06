package com.wilton.playground.user.service;

import static com.wilton.playground.common.util.ArgumentValueUtil.callIfNotOmittedRejectNull;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityConstants;
import com.wilton.playground.common.shared.AthleticProfileVisibility;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.domain.Follow;
import com.wilton.playground.user.domain.ProfileVisibility;
import com.wilton.playground.user.domain.UserPreferences;
import com.wilton.playground.user.repository.AthleticProfileVisibilityRow;
import com.wilton.playground.user.repository.FollowRepository;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.repository.UserPreferencesRepository;
import com.wilton.playground.user.service.dto.UpdateUserPreferencesRequest;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserPreferencesService {

    private final UserPreferencesRepository userPreferencesRepository;
    private final FollowRepository followRepository;
    private final PlaygroundUserRepository playgroundUserRepository;
    private final BulkFollowPublisher bulkFollowPublisher;

    @Autowired
    public UserPreferencesService(
            UserPreferencesRepository userPreferencesRepository,
            FollowRepository followRepository,
            PlaygroundUserRepository playgroundUserRepository,
            BulkFollowPublisher bulkFollowPublisher) {
        this.userPreferencesRepository = userPreferencesRepository;
        this.followRepository = followRepository;
        this.playgroundUserRepository = playgroundUserRepository;
        this.bulkFollowPublisher = bulkFollowPublisher;
    }

    @Transactional(readOnly = true)
    public UserPreferences getByUserId(Long userId) {
        return userPreferencesRepository
                .findByPlaygroundUser_Id(userId)
                .orElseThrow(() -> new ResourceNotFoundException("UserPreferences", "userId", userId));
    }

    @Transactional
    public UserPreferences updatePreferences(Long userId, UpdateUserPreferencesRequest request) {
        UserPreferences preferences = userPreferencesRepository
                .findByPlaygroundUser_Id(userId)
                .orElseThrow(() -> new ResourceNotFoundException("UserPreferences", "userId", userId));

        callIfNotOmittedRejectNull(request.getMeasurementUnit(), preferences::setMeasurementUnit, "measurementUnit");
        callIfNotOmittedRejectNull(
                request.getNotificationsEnabled(), preferences::setNotificationsEnabled, "notificationsEnabled");
        callIfNotOmittedRejectNull(
                request.getEmailDigestFrequency(), preferences::setEmailDigestFrequency, "emailDigestFrequency");
        ProfileVisibility oldVisibility = preferences.getProfileVisibility();
        callIfNotOmittedRejectNull(
                request.getProfileVisibility(), preferences::setProfileVisibility, "profileVisibility");
        ProfileVisibility newVisibility = preferences.getProfileVisibility();

        if (oldVisibility == ProfileVisibility.PRIVATE && newVisibility == ProfileVisibility.PUBLIC) {
            bulkFollowPublisher.acceptAllFollowRequests(userId);
        }

        callIfNotOmittedRejectNull(request.getShowOnlineStatus(), preferences::setShowOnlineStatus, "showOnlineStatus");
        callIfNotOmittedRejectNull(request.getShowGameHistory(), preferences::setShowGameHistory, "showGameHistory");
        callIfNotOmittedRejectNull(request.getShowStatistics(), preferences::setShowStatistics, "showStatistics");
        callIfNotOmittedRejectNull(request.getPreferredSports(), preferences::setPreferredSports, "preferredSports");

        return userPreferencesRepository.save(preferences);
    }

    @Transactional(readOnly = true)
    public boolean isProfileVisibleTo(Long targetUserId, PlaygroundPrincipal principal) {
        return isProfileVisibleTo(getByUserId(targetUserId), principal, targetUserId);
    }

    public boolean isProfileVisibleTo(UserPreferences prefs, PlaygroundPrincipal principal, Long targetUserId) {
        if (prefs.getProfileVisibility() != ProfileVisibility.PRIVATE) {
            return true;
        }
        if (principal == null) {
            return false;
        }
        if (principal.id().equals(targetUserId)) {
            return true;
        }
        return followRepository.existsByFollower_IdAndFollowing_Id(principal.id(), targetUserId);
    }

    @Transactional(readOnly = true)
    public Set<Long> filterGameHistoryVisible(Collection<Long> userIds, PlaygroundPrincipal viewer) {
        Long viewerId = signedInId(viewer);
        Set<Long> visible = new HashSet<>();
        Set<Long> others = new HashSet<>(userIds);
        if (viewerId != null && others.remove(viewerId)) {
            visible.add(viewerId);
        }
        if (others.isEmpty()) {
            return visible;
        }

        Map<Long, UserPreferences> prefsById = preferencesByUserId(others);
        Set<Long> privateWithHistoryShown = new HashSet<>();
        for (Long userId : others) {
            UserPreferences prefs = prefsById.get(userId);
            if (prefs == null) {
                visible.add(userId);
            } else if (prefs.isShowGameHistory()) {
                if (prefs.getProfileVisibility() == ProfileVisibility.PUBLIC) {
                    visible.add(userId);
                } else if (viewerId != null) {
                    privateWithHistoryShown.add(userId);
                }
            }
        }
        visible.addAll(followedAmong(viewerId, privateWithHistoryShown));
        return visible;
    }

    @Transactional(readOnly = true)
    public Set<Long> filterAthleticProfileVisible(Collection<Long> userIds, PlaygroundPrincipal viewer) {
        Long viewerId = signedInId(viewer);
        Set<Long> visible = new HashSet<>();
        Set<Long> others = new HashSet<>(userIds);
        if (viewerId != null && others.remove(viewerId)) {
            visible.add(viewerId);
        }
        if (others.isEmpty()) {
            return visible;
        }

        Set<Long> athleticPublic = new HashSet<>();
        Set<Long> needsFollow = new HashSet<>();
        for (AthleticProfileVisibilityRow row : playgroundUserRepository.findAthleticProfileVisibilityByIdIn(others)) {
            if (row.getAthleticProfileVisibility() == AthleticProfileVisibility.PUBLIC) {
                athleticPublic.add(row.getId());
            } else if (row.getAthleticProfileVisibility() == AthleticProfileVisibility.FOLLOWERS_ONLY
                    && viewerId != null) {
                needsFollow.add(row.getId());
            }
        }
        if (!athleticPublic.isEmpty()) {
            Map<Long, UserPreferences> prefsById = preferencesByUserId(athleticPublic);
            for (Long userId : athleticPublic) {
                UserPreferences prefs = prefsById.get(userId);
                if (prefs == null || prefs.getProfileVisibility() != ProfileVisibility.PRIVATE) {
                    visible.add(userId);
                } else if (viewerId != null) {
                    needsFollow.add(userId);
                }
            }
        }
        visible.addAll(followedAmong(viewerId, needsFollow));
        return visible;
    }

    private static Long signedInId(PlaygroundPrincipal viewer) {
        return viewer != null && !SecurityConstants.ANONYMOUS_USER_ID.equals(viewer.id()) ? viewer.id() : null;
    }

    private Set<Long> followedAmong(Long viewerId, Set<Long> userIds) {
        if (userIds.isEmpty()) {
            return Set.of();
        }
        Set<Long> followed = new HashSet<>();
        for (Follow follow : followRepository.findByFollower_IdAndFollowing_IdIn(viewerId, userIds)) {
            followed.add(follow.getFollowing().getId());
        }
        return followed;
    }

    public void applyBatchMasking(Collection<UserGraphQLDto> dtos, PlaygroundPrincipal principal) {
        List<Long> userIds = dtos.stream()
                .filter(Objects::nonNull)
                .map(UserGraphQLDto::getId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();

        if (userIds.isEmpty()) {
            return;
        }

        Map<Long, UserPreferences> prefsById = preferencesByUserId(userIds);
        for (UserGraphQLDto dto : dtos) {
            if (dto == null) {
                continue;
            }
            Long dtoUserId = dto.getId();
            if (dtoUserId == null) {
                continue;
            }
            UserPreferences prefs = prefsById.get(dtoUserId);
            if (prefs != null && !isProfileVisibleTo(prefs, principal, dtoUserId)) {
                applyPartialUserMasking(dto);
            }
        }
    }

    private Map<Long, UserPreferences> preferencesByUserId(Collection<Long> userIds) {
        Map<Long, UserPreferences> prefsById = new HashMap<>();
        for (UserPreferences prefs : userPreferencesRepository.findByPlaygroundUser_IdIn(userIds)) {
            prefsById.put(prefs.getPlaygroundUser().getId(), prefs);
        }
        return prefsById;
    }

    public static void applyPartialUserMasking(UserGraphQLDto dto) {
        dto.setFirstName(null);
        dto.setLastName(null);
        dto.setBiography(null);
    }
}
