package com.wilton.playground.user.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.notification.domain.NotificationTemplate;
import com.wilton.playground.notification.service.NotificationPublisher;
import com.wilton.playground.notification.service.dto.CreateNotificationRequest;
import com.wilton.playground.user.domain.Follow;
import com.wilton.playground.user.domain.FollowRequest;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.domain.ProfileVisibility;
import com.wilton.playground.user.domain.UserBlock;
import com.wilton.playground.user.domain.UserPreferences;
import com.wilton.playground.user.exception.SelfActionException;
import com.wilton.playground.user.repository.FollowRepository;
import com.wilton.playground.user.repository.FollowRequestRepository;
import com.wilton.playground.user.repository.UserBlockRepository;
import com.wilton.playground.user.service.FollowRequestService;
import com.wilton.playground.user.service.FollowRequestService.CreateFollowRequestResult;
import com.wilton.playground.user.service.FollowService;
import com.wilton.playground.user.service.PlaygroundUserService;
import com.wilton.playground.user.service.UserPreferencesService;
import com.wilton.playground.user.service.dto.UnfollowResult;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FollowServiceImpl implements FollowService {

    private static final Logger log = LoggerFactory.getLogger(FollowServiceImpl.class);

    private final FollowRepository followRepository;
    private final FollowRequestRepository followRequestRepository;
    private final UserBlockRepository userBlockRepository;
    private final PlaygroundUserService playgroundUserService;
    private final NotificationPublisher notificationPublisher;
    private final UserPreferencesService userPreferencesService;
    private final FollowRequestService followRequestService;

    @Autowired
    public FollowServiceImpl(
            FollowRepository followRepository,
            FollowRequestRepository followRequestRepository,
            UserBlockRepository userBlockRepository,
            PlaygroundUserService playgroundUserService,
            NotificationPublisher notificationPublisher,
            UserPreferencesService userPreferencesService,
            FollowRequestService followRequestService) {
        this.followRepository = followRepository;
        this.followRequestRepository = followRequestRepository;
        this.userBlockRepository = userBlockRepository;
        this.playgroundUserService = playgroundUserService;
        this.notificationPublisher = notificationPublisher;
        this.userPreferencesService = userPreferencesService;
        this.followRequestService = followRequestService;
    }

    @Override
    @Transactional
    public FollowUserResult followUser(String targetUserId, PlaygroundPrincipal principal) {
        if (principal.id().equals(targetUserId)) {
            throw new SelfActionException("Cannot follow yourself");
        }

        PlaygroundUser principalUser = playgroundUserService.getUserStrict(principal.id(), principal);
        PlaygroundUser targetUser = playgroundUserService.getUserStrict(targetUserId, principal);

        boolean blocked = userBlockRepository.existsByBlockerIdAndBlockedIdOrBlockerIdAndBlockedId(
                principal.id(), targetUserId, targetUserId, principal.id());
        if (blocked) {
            throw new AccessDeniedException("Cannot follow: one of the users has blocked the other");
        }

        Optional<Follow> existing = followRepository.findByFollowerIdAndFollowingId(principal.id(), targetUserId);
        if (existing.isPresent()) {
            return new FollowUserResult.InstantFollow(existing.get());
        }

        // Check if target is PRIVATE — route to follow request
        UserPreferences targetPrefs = userPreferencesService.getByUserId(targetUserId);
        if (targetPrefs.getProfileVisibility() == ProfileVisibility.PRIVATE) {
            Optional<FollowRequest> existingRequest =
                    followRequestRepository.findByRequesterIdAndTargetId(principal.id(), targetUserId);
            if (existingRequest.isPresent()) {
                return new FollowUserResult.RequestAlreadyExists(existingRequest.get());
            }

            CreateFollowRequestResult createResult = followRequestService.create(principalUser, targetUser);
            return switch (createResult) {
                case CreateFollowRequestResult.RequestCreated(var request) -> new FollowUserResult.RequestSent(request);
                case CreateFollowRequestResult.InstantFollowCreated(var follow) ->
                    new FollowUserResult.InstantFollow(follow);
            };
        }

        // PUBLIC target — instant follow
        Follow follow = new Follow();
        follow.setFollower(principalUser);
        follow.setFollowing(targetUser);
        Follow saved = followRepository.save(follow);

        // TOCTOU re-check
        boolean blockedAfterSave = userBlockRepository.existsByBlockerIdAndBlockedIdOrBlockerIdAndBlockedId(
                principal.id(), targetUserId, targetUserId, principal.id());
        if (blockedAfterSave) {
            followRepository.delete(saved);
            throw new AccessDeniedException("Cannot follow: one of the users has blocked the other");
        }

        notificationPublisher.publish(CreateNotificationRequest.builder()
                .template(NotificationTemplate.NEW_FOLLOWER)
                .recipientId(targetUserId)
                .tokenMap(Map.of("followerId", principal.id()))
                .build());

        log.debug("User {} followed user {}", principal.id(), targetUserId);
        return new FollowUserResult.InstantFollow(saved);
    }

    @Override
    @Transactional
    public Optional<UnfollowResult> unfollowUser(String targetUserId, PlaygroundPrincipal principal) {
        if (principal.id().equals(targetUserId)) {
            throw new SelfActionException("Cannot unfollow yourself");
        }

        playgroundUserService.getUserStrict(targetUserId, principal);

        Optional<Follow> followOptional = followRepository.findByFollowerIdAndFollowingId(principal.id(), targetUserId);
        if (followOptional.isEmpty()) {
            return Optional.empty();
        }

        Follow follow = followOptional.get();
        boolean wasMutualFollow = followRepository.existsByFollowerIdAndFollowingId(targetUserId, principal.id());
        followRepository.delete(follow);

        log.debug("User {} unfollowed user {}", principal.id(), targetUserId);
        return Optional.of(new UnfollowResult(follow, wasMutualFollow));
    }

    @Override
    @Transactional
    public Optional<Follow> removeFollower(String followerUserId, PlaygroundPrincipal principal) {
        if (principal.id().equals(followerUserId)) {
            throw new SelfActionException("Cannot remove yourself as a follower");
        }

        Optional<Follow> followOptional =
                followRepository.findByFollowerIdAndFollowingId(followerUserId, principal.id());
        if (followOptional.isEmpty()) {
            return Optional.empty();
        }

        Follow follow = followOptional.get();
        followRepository.delete(follow);

        log.debug("User {} removed follower {}", principal.id(), followerUserId);
        return Optional.of(follow);
    }

    @Override
    public Window<Follow> getFollowers(String userId, Scrollable scrollable, BlockedUserContext blockedUserContext) {
        Window<Follow> window = followRepository.findByFollowingId(
                userId, scrollable.position(), scrollable.limit(), scrollable.sort());
        return filterBlockedFromWindow(
                window, blockedUserContext, f -> f.getFollower().getId());
    }

    @Override
    public Window<Follow> getFollowing(String userId, Scrollable scrollable, BlockedUserContext blockedUserContext) {
        Window<Follow> window =
                followRepository.findByFollowerId(userId, scrollable.position(), scrollable.limit(), scrollable.sort());
        return filterBlockedFromWindow(
                window, blockedUserContext, f -> f.getFollowing().getId());
    }

    private Window<Follow> filterBlockedFromWindow(
            Window<Follow> window, BlockedUserContext blockedUserContext, Function<Follow, String> userIdExtractor) {
        Set<String> blockedIds = blockedUserContext.getBlockedUserIds();
        List<Follow> content = window.getContent();
        List<Follow> filtered = new ArrayList<>();
        List<Integer> originalIndices = new ArrayList<>();
        for (int i = 0; i < content.size(); i++) {
            Follow f = content.get(i);
            if (!blockedIds.contains(userIdExtractor.apply(f))) {
                filtered.add(f);
                originalIndices.add(i);
            }
        }
        return Window.from(filtered, index -> window.positionAt(originalIndices.get(index)), window.hasNext());
    }

    @Override
    public Window<PlaygroundUser> getMutualFollows(Scrollable scrollable, PlaygroundPrincipal principal) {
        Window<Follow> following = followRepository.findByFollowerId(
                principal.id(), scrollable.position(), scrollable.limit(), scrollable.sort());
        List<Follow> content = following.getContent();
        Set<String> followingIds =
                content.stream().map(f -> f.getFollowing().getId()).collect(Collectors.toSet());
        if (followingIds.isEmpty()) {
            return Window.from(List.of(), index -> ScrollPosition.keyset(), false);
        }
        Set<String> mutualIds = followRepository.findByFollowingIdAndFollowerIdIn(principal.id(), followingIds).stream()
                .map(f -> f.getFollower().getId())
                .collect(Collectors.toSet());
        // Preserve original page order: iterate content, keep mutual entries, track original index
        List<PlaygroundUser> mutualUsers = new ArrayList<>();
        List<Integer> originalIndices = new ArrayList<>();
        for (int i = 0; i < content.size(); i++) {
            Follow f = content.get(i);
            if (mutualIds.contains(f.getFollowing().getId())) {
                mutualUsers.add(f.getFollowing());
                originalIndices.add(i);
            }
        }
        return Window.from(mutualUsers, index -> following.positionAt(originalIndices.get(index)), following.hasNext());
    }

    @Override
    public Window<UserBlock> getBlockedUsers(Scrollable scrollable, PlaygroundPrincipal principal) {
        return userBlockRepository.findByBlockerId(
                principal.id(), scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    public long countFollowers(String userId) {
        return followRepository.countByFollowingId(userId);
    }

    @Override
    public long countFollowing(String userId) {
        return followRepository.countByFollowerId(userId);
    }

    @Override
    public Map<String, Long> batchCountFollowers(Set<String> userIds) {
        return toCountMap(followRepository.countFollowersByFollowingIdIn(userIds));
    }

    @Override
    public Map<String, Long> batchCountFollowing(Set<String> userIds) {
        return toCountMap(followRepository.countFollowingByFollowerIdIn(userIds));
    }

    private Map<String, Long> toCountMap(List<Object[]> rows) {
        Map<String, Long> result = new HashMap<>();
        for (Object[] row : rows) {
            result.put((String) row[0], (Long) row[1]);
        }
        return result;
    }

    @Override
    public boolean isFollowing(String followerId, String followingId) {
        return followRepository.existsByFollowerIdAndFollowingId(followerId, followingId);
    }

    @Override
    public Set<String> filterFollowing(String viewerId, Set<String> userIds) {
        return followRepository.findByFollowerIdAndFollowingIdIn(viewerId, userIds).stream()
                .map(f -> f.getFollowing().getId())
                .collect(Collectors.toSet());
    }

    @Override
    public Set<String> filterFollowers(String viewerId, Set<String> userIds) {
        return followRepository.findByFollowingIdAndFollowerIdIn(viewerId, userIds).stream()
                .map(f -> f.getFollower().getId())
                .collect(Collectors.toSet());
    }

    @Override
    public boolean areMutualFollows(String userId1, String userId2) {
        return isFollowing(userId1, userId2) && isFollowing(userId2, userId1);
    }

    @Override
    @Transactional
    public UserBlock blockUser(String targetUserId, PlaygroundPrincipal principal) {
        if (principal.id().equals(targetUserId)) {
            throw new SelfActionException("Cannot block yourself");
        }

        PlaygroundUser targetUser = playgroundUserService.getUserStrict(targetUserId, principal);

        followRepository.deleteByFollowerIdAndFollowingIdOrFollowerIdAndFollowingId(
                principal.id(), targetUserId, targetUserId, principal.id());

        followRequestRepository.deleteByRequesterIdAndTargetIdOrRequesterIdAndTargetId(
                principal.id(), targetUserId, targetUserId, principal.id());

        Optional<UserBlock> existing = userBlockRepository.findByBlockerIdAndBlockedId(principal.id(), targetUserId);
        if (existing.isPresent()) {
            return existing.get();
        }

        PlaygroundUser principalUser = playgroundUserService.getUserStrict(principal.id(), principal);
        UserBlock userBlock = new UserBlock();
        userBlock.setBlocker(principalUser);
        userBlock.setBlocked(targetUser);

        log.debug("User {} blocked user {}", principal.id(), targetUserId);
        return userBlockRepository.save(userBlock);
    }

    @Override
    @Transactional
    public void unblockUser(String targetUserId, PlaygroundPrincipal principal) {
        UserBlock userBlock = userBlockRepository
                .findByBlockerIdAndBlockedId(principal.id(), targetUserId)
                .orElseThrow(() -> new ResourceNotFoundException("blocked_user", "userId", targetUserId));

        userBlockRepository.delete(userBlock);
        log.debug("User {} unblocked user {}", principal.id(), targetUserId);
    }

    @Override
    public boolean isEitherUserBlocked(String userId1, String userId2) {
        return userBlockRepository.existsByBlockerIdAndBlockedIdOrBlockerIdAndBlockedId(
                userId1, userId2, userId2, userId1);
    }
}
