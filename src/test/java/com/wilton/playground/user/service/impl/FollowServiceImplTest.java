package com.wilton.playground.user.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.notification.NotificationTemplate;
import com.wilton.playground.notification.service.NotificationPublisher;
import com.wilton.playground.notification.service.dto.CreateNotificationRequest;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.domain.Follow;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.exception.SelfActionException;
import com.wilton.playground.user.repository.FollowRepository;
import com.wilton.playground.user.repository.UserBlockRepository;
import com.wilton.playground.user.service.FollowService;
import com.wilton.playground.user.service.PlaygroundUserService;
import com.wilton.playground.user.service.dto.UnfollowResult;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

class FollowServiceImplTest {

    private FollowService followService;

    @Mock
    private FollowRepository followRepository;

    @Mock
    private UserBlockRepository userBlockRepository;

    @Mock
    private PlaygroundUserService playgroundUserService;

    @Mock
    private NotificationPublisher notificationPublisher;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        followService = new FollowServiceImpl(
                followRepository, userBlockRepository, playgroundUserService, notificationPublisher);
    }

    // -------------------------------------------------------------------------
    // followUser
    // -------------------------------------------------------------------------

    @Nested
    class FollowUser {

        @Test
        void selfFollow_throwsSelfActionException() {
            PlaygroundPrincipal principal = createPrincipal("user-a");

            assertThatThrownBy(() -> followService.followUser("user-a", principal))
                    .isInstanceOf(SelfActionException.class)
                    .hasMessage("Cannot follow yourself");

            verify(followRepository, never()).save(any(Follow.class));
        }

        @Test
        void targetNotFound_throwsResourceNotFoundException() {
            PlaygroundPrincipal principal = createPrincipal("user-a");

            when(playgroundUserService.getUserStrict(eq("user-b"), any(PlaygroundPrincipal.class)))
                    .thenThrow(new ResourceNotFoundException("user", "id", "user-b"));

            assertThatThrownBy(() -> followService.followUser("user-b", principal))
                    .isInstanceOf(ResourceNotFoundException.class);

            verify(followRepository, never()).save(any(Follow.class));
        }

        @Test
        void eitherUserBlocked_throwsAccessDeniedException() {
            PlaygroundPrincipal principal = createPrincipal("user-a");
            PlaygroundUser targetUser = createUser("user-b");

            when(playgroundUserService.getUserStrict(eq("user-b"), any(PlaygroundPrincipal.class)))
                    .thenReturn(targetUser);
            when(userBlockRepository.existsByBlockerIdAndBlockedIdOrBlockerIdAndBlockedId(
                            "user-a", "user-b", "user-b", "user-a"))
                    .thenReturn(true);

            assertThatThrownBy(() -> followService.followUser("user-b", principal))
                    .isInstanceOf(AccessDeniedException.class)
                    .hasMessage("Cannot follow: one of the users has blocked the other");

            verify(followRepository, never()).save(any(Follow.class));
        }

        @Test
        void alreadyFollowing_returnsExisting() {
            PlaygroundPrincipal principal = createPrincipal("user-a");
            PlaygroundUser targetUser = createUser("user-b");
            Follow existingFollow = createFollow("user-a", "user-b");

            when(playgroundUserService.getUserStrict(eq("user-b"), any(PlaygroundPrincipal.class)))
                    .thenReturn(targetUser);
            when(userBlockRepository.existsByBlockerIdAndBlockedIdOrBlockerIdAndBlockedId(
                            "user-a", "user-b", "user-b", "user-a"))
                    .thenReturn(false);
            when(followRepository.findByFollowerIdAndFollowingId("user-a", "user-b"))
                    .thenReturn(Optional.of(existingFollow));

            Follow result = followService.followUser("user-b", principal);

            assertThat(result).isSameAs(existingFollow);
            verify(followRepository, never()).save(any(Follow.class));
            verify(notificationPublisher, never()).publish(any(CreateNotificationRequest.class));
        }

        @Test
        void successfulFollow_createsAndPublishesNotification() {
            PlaygroundPrincipal principal = createPrincipal("user-a");
            PlaygroundUser targetUser = createUser("user-b");
            PlaygroundUser followerUser = createUser("user-a");
            Follow savedFollow = createFollow("user-a", "user-b");

            when(playgroundUserService.getUserStrict(eq("user-b"), any(PlaygroundPrincipal.class)))
                    .thenReturn(targetUser);
            when(playgroundUserService.getUserStrict(eq("user-a"), any(PlaygroundPrincipal.class)))
                    .thenReturn(followerUser);
            when(userBlockRepository.existsByBlockerIdAndBlockedIdOrBlockerIdAndBlockedId(
                            "user-a", "user-b", "user-b", "user-a"))
                    .thenReturn(false);
            when(followRepository.findByFollowerIdAndFollowingId("user-a", "user-b"))
                    .thenReturn(Optional.empty());
            when(followRepository.save(any(Follow.class))).thenReturn(savedFollow);

            Follow result = followService.followUser("user-b", principal);

            assertThat(result).isSameAs(savedFollow);
            verify(followRepository).save(any(Follow.class));

            ArgumentCaptor<CreateNotificationRequest> captor = ArgumentCaptor.forClass(CreateNotificationRequest.class);
            verify(notificationPublisher).publish(captor.capture());
            CreateNotificationRequest published = captor.getValue();
            assertThat(published.getTemplate()).isEqualTo(NotificationTemplate.FRIEND_REQUEST_RECEIVED);
            assertThat(published.getRecipientId()).isEqualTo("user-b");
            assertThat(published.getTokenMap()).containsEntry("followerId", "user-a");
        }

        @Test
        void blockAppearsAfterSave_deletesFollowAndThrows() {
            PlaygroundPrincipal principal = createPrincipal("user-a");
            PlaygroundUser targetUser = createUser("user-b");
            PlaygroundUser followerUser = createUser("user-a");
            Follow savedFollow = createFollow("user-a", "user-b");

            when(playgroundUserService.getUserStrict(eq("user-b"), any(PlaygroundPrincipal.class)))
                    .thenReturn(targetUser);
            when(playgroundUserService.getUserStrict(eq("user-a"), any(PlaygroundPrincipal.class)))
                    .thenReturn(followerUser);
            when(followRepository.findByFollowerIdAndFollowingId("user-a", "user-b"))
                    .thenReturn(Optional.empty());
            when(followRepository.save(any(Follow.class))).thenReturn(savedFollow);

            // First check (pre-save) returns false, second check (post-save) returns true
            when(userBlockRepository.existsByBlockerIdAndBlockedIdOrBlockerIdAndBlockedId(
                            "user-a", "user-b", "user-b", "user-a"))
                    .thenReturn(false)
                    .thenReturn(true);

            assertThatThrownBy(() -> followService.followUser("user-b", principal))
                    .isInstanceOf(AccessDeniedException.class)
                    .hasMessage("Cannot follow: one of the users has blocked the other");

            verify(followRepository).delete(savedFollow);
            verify(notificationPublisher, never()).publish(any(CreateNotificationRequest.class));
        }
    }

    // -------------------------------------------------------------------------
    // unfollowUser
    // -------------------------------------------------------------------------

    @Nested
    class UnfollowUser {

        @Test
        void selfUnfollow_throwsSelfActionException() {
            PlaygroundPrincipal principal = createPrincipal("user-a");

            assertThatThrownBy(() -> followService.unfollowUser("user-a", principal))
                    .isInstanceOf(SelfActionException.class)
                    .hasMessage("Cannot unfollow yourself");
        }

        @Test
        void targetNotFound_throwsResourceNotFoundException() {
            PlaygroundPrincipal principal = createPrincipal("user-a");

            when(playgroundUserService.getUserStrict(eq("user-b"), any(PlaygroundPrincipal.class)))
                    .thenThrow(new ResourceNotFoundException("user", "id", "user-b"));

            assertThatThrownBy(() -> followService.unfollowUser("user-b", principal))
                    .isInstanceOf(ResourceNotFoundException.class);
        }

        @Test
        void notFollowing_returnsEmpty() {
            PlaygroundPrincipal principal = createPrincipal("user-a");
            PlaygroundUser targetUser = createUser("user-b");

            when(playgroundUserService.getUserStrict(eq("user-b"), any(PlaygroundPrincipal.class)))
                    .thenReturn(targetUser);
            when(followRepository.findByFollowerIdAndFollowingId("user-a", "user-b"))
                    .thenReturn(Optional.empty());

            Optional<UnfollowResult> result = followService.unfollowUser("user-b", principal);

            assertThat(result).isEmpty();
            verify(followRepository, never()).delete(any(Follow.class));
        }

        @Test
        void followingNotMutual_returnsResultWithFalse() {
            PlaygroundPrincipal principal = createPrincipal("user-a");
            PlaygroundUser targetUser = createUser("user-b");
            Follow follow = createFollow("user-a", "user-b");

            when(playgroundUserService.getUserStrict(eq("user-b"), any(PlaygroundPrincipal.class)))
                    .thenReturn(targetUser);
            when(followRepository.findByFollowerIdAndFollowingId("user-a", "user-b"))
                    .thenReturn(Optional.of(follow));
            when(followRepository.existsByFollowerIdAndFollowingId("user-b", "user-a"))
                    .thenReturn(false);

            Optional<UnfollowResult> result = followService.unfollowUser("user-b", principal);

            assertThat(result).isPresent();
            assertThat(result.get().deletedFollow()).isSameAs(follow);
            assertThat(result.get().wasMutualFollow()).isFalse();
            verify(followRepository).delete(follow);
        }

        @Test
        void mutualFollow_returnsResultWithTrue() {
            PlaygroundPrincipal principal = createPrincipal("user-a");
            PlaygroundUser targetUser = createUser("user-b");
            Follow follow = createFollow("user-a", "user-b");

            when(playgroundUserService.getUserStrict(eq("user-b"), any(PlaygroundPrincipal.class)))
                    .thenReturn(targetUser);
            when(followRepository.findByFollowerIdAndFollowingId("user-a", "user-b"))
                    .thenReturn(Optional.of(follow));
            when(followRepository.existsByFollowerIdAndFollowingId("user-b", "user-a"))
                    .thenReturn(true);

            Optional<UnfollowResult> result = followService.unfollowUser("user-b", principal);

            assertThat(result).isPresent();
            assertThat(result.get().deletedFollow()).isSameAs(follow);
            assertThat(result.get().wasMutualFollow()).isTrue();
            verify(followRepository).delete(follow);
        }
    }

    // -------------------------------------------------------------------------
    // removeFollower
    // -------------------------------------------------------------------------

    @Nested
    class RemoveFollower {

        @Test
        void selfRemove_throwsSelfActionException() {
            PlaygroundPrincipal principal = createPrincipal("user-a");

            assertThatThrownBy(() -> followService.removeFollower("user-a", principal))
                    .isInstanceOf(SelfActionException.class)
                    .hasMessage("Cannot remove yourself as a follower");
        }

        @Test
        void notFollower_returnsEmpty() {
            PlaygroundPrincipal principal = createPrincipal("user-a");

            when(followRepository.findByFollowerIdAndFollowingId("user-b", "user-a"))
                    .thenReturn(Optional.empty());

            Optional<Follow> result = followService.removeFollower("user-b", principal);

            assertThat(result).isEmpty();
            verify(followRepository, never()).delete(any(Follow.class));
        }

        @Test
        void successfulRemoval_deletesFollow() {
            PlaygroundPrincipal principal = createPrincipal("user-a");
            Follow follow = createFollow("user-b", "user-a");

            when(followRepository.findByFollowerIdAndFollowingId("user-b", "user-a"))
                    .thenReturn(Optional.of(follow));

            Optional<Follow> result = followService.removeFollower("user-b", principal);

            assertThat(result).isPresent();
            assertThat(result.get()).isSameAs(follow);
            verify(followRepository).delete(follow);
        }
    }

    // -------------------------------------------------------------------------
    // Helper methods
    // -------------------------------------------------------------------------

    private PlaygroundPrincipal createPrincipal(String userId) {
        return new PlaygroundPrincipal(
                userId,
                "testuser",
                "test@example.com",
                "Test",
                "User",
                "Test User",
                Set.of(new SimpleGrantedAuthority("ROLE-user")),
                Locale.US);
    }

    private PlaygroundUser createUser(String userId) {
        PlaygroundUser user = new PlaygroundUser();
        user.setId(userId);
        return user;
    }

    private Follow createFollow(String followerId, String followingId) {
        PlaygroundUser follower = createUser(followerId);
        PlaygroundUser following = createUser(followingId);
        Follow follow = new Follow();
        follow.setFollower(follower);
        follow.setFollowing(following);
        return follow;
    }
}
