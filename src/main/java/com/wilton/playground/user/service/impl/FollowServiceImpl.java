package com.wilton.playground.user.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.notification.NotificationTemplate;
import com.wilton.playground.notification.service.NotificationPublisher;
import com.wilton.playground.notification.service.dto.CreateNotificationRequest;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.domain.Follow;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.domain.UserBlock;
import com.wilton.playground.user.exception.SelfActionException;
import com.wilton.playground.user.repository.FollowRepository;
import com.wilton.playground.user.repository.UserBlockRepository;
import com.wilton.playground.user.service.BlockedUserContext;
import com.wilton.playground.user.service.FollowService;
import com.wilton.playground.user.service.PlaygroundUserService;
import com.wilton.playground.user.service.dto.UnfollowResult;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Window;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FollowServiceImpl implements FollowService {

    private static final Logger log = LoggerFactory.getLogger(FollowServiceImpl.class);

    private final FollowRepository followRepository;
    private final UserBlockRepository userBlockRepository;
    private final PlaygroundUserService playgroundUserService;
    private final NotificationPublisher notificationPublisher;

    @Autowired
    public FollowServiceImpl(
            FollowRepository followRepository,
            UserBlockRepository userBlockRepository,
            PlaygroundUserService playgroundUserService,
            NotificationPublisher notificationPublisher) {
        this.followRepository = followRepository;
        this.userBlockRepository = userBlockRepository;
        this.playgroundUserService = playgroundUserService;
        this.notificationPublisher = notificationPublisher;
    }

    @Override
    @Transactional
    public Follow followUser(String targetUserId, PlaygroundPrincipal principal) {
        if (principal.id().equals(targetUserId)) {
            throw new SelfActionException("Cannot follow yourself");
        }

        PlaygroundUser targetUser = playgroundUserService.getUserStrict(targetUserId, principal);

        boolean blocked = userBlockRepository.existsByBlockerIdAndBlockedIdOrBlockerIdAndBlockedId(
                principal.id(), targetUserId, targetUserId, principal.id());
        if (blocked) {
            throw new AccessDeniedException("Cannot follow: one of the users has blocked the other");
        }

        Optional<Follow> existing = followRepository.findByFollowerIdAndFollowingId(principal.id(), targetUserId);
        if (existing.isPresent()) {
            return existing.get();
        }

        Follow follow = new Follow();
        follow.setFollower(playgroundUserService.getUserStrict(principal.id(), principal));
        follow.setFollowing(targetUser);
        Follow saved = followRepository.save(follow);

        // TOCTOU re-check: a concurrent blockUser may have run between the first check and save
        boolean blockedAfterSave = userBlockRepository.existsByBlockerIdAndBlockedIdOrBlockerIdAndBlockedId(
                principal.id(), targetUserId, targetUserId, principal.id());
        if (blockedAfterSave) {
            followRepository.delete(saved);
            throw new AccessDeniedException("Cannot follow: one of the users has blocked the other");
        }

        notificationPublisher.publish(CreateNotificationRequest.builder()
                .template(NotificationTemplate.FRIEND_REQUEST_RECEIVED)
                .recipientId(targetUserId)
                .tokenMap(Map.of("followerId", principal.id()))
                .build());

        log.debug("User {} followed user {}", principal.id(), targetUserId);
        return saved;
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
        throw new UnsupportedOperationException("Not yet implemented");
    }

    @Override
    public Window<Follow> getFollowing(String userId, Scrollable scrollable, BlockedUserContext blockedUserContext) {
        throw new UnsupportedOperationException("Not yet implemented");
    }

    @Override
    public Window<PlaygroundUser> getMutualFollows(Scrollable scrollable, PlaygroundPrincipal principal) {
        throw new UnsupportedOperationException("Not yet implemented");
    }

    @Override
    public Window<UserBlock> getBlockedUsers(Scrollable scrollable, PlaygroundPrincipal principal) {
        throw new UnsupportedOperationException("Not yet implemented");
    }

    @Override
    public long countFollowers(String userId) {
        throw new UnsupportedOperationException("Not yet implemented");
    }

    @Override
    public long countFollowing(String userId) {
        throw new UnsupportedOperationException("Not yet implemented");
    }

    @Override
    public Map<String, Long> batchCountFollowers(Set<String> userIds) {
        throw new UnsupportedOperationException("Not yet implemented");
    }

    @Override
    public Map<String, Long> batchCountFollowing(Set<String> userIds) {
        throw new UnsupportedOperationException("Not yet implemented");
    }

    @Override
    public boolean isFollowing(String followerId, String followingId) {
        throw new UnsupportedOperationException("Not yet implemented");
    }

    @Override
    public Set<String> filterFollowing(String viewerId, Set<String> userIds) {
        throw new UnsupportedOperationException("Not yet implemented");
    }

    @Override
    public Set<String> filterFollowers(String viewerId, Set<String> userIds) {
        throw new UnsupportedOperationException("Not yet implemented");
    }

    @Override
    public boolean areMutualFollows(String userId1, String userId2) {
        throw new UnsupportedOperationException("Not yet implemented");
    }

    @Override
    public UserBlock blockUser(String targetUserId, PlaygroundPrincipal principal) {
        throw new UnsupportedOperationException("Not yet implemented");
    }

    @Override
    public void unblockUser(String targetUserId, PlaygroundPrincipal principal) {
        throw new UnsupportedOperationException("Not yet implemented");
    }

    @Override
    public boolean isEitherUserBlocked(String userId1, String userId2) {
        return userBlockRepository.existsByBlockerIdAndBlockedIdOrBlockerIdAndBlockedId(
                userId1, userId2, userId2, userId1);
    }
}
