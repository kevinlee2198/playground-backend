package com.wilton.playground.user.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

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
import com.wilton.playground.user.service.FollowService;
import com.wilton.playground.user.service.FollowService.FollowUserResult;
import com.wilton.playground.user.service.PlaygroundUserService;
import com.wilton.playground.user.service.UserPreferencesService;
import com.wilton.playground.user.service.dto.UnfollowResult;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

class FollowServiceImplTest {

    private FollowService followService;

    @Mock
    private FollowRepository followRepository;

    @Mock
    private FollowRequestRepository followRequestRepository;

    @Mock
    private UserBlockRepository userBlockRepository;

    @Mock
    private PlaygroundUserService playgroundUserService;

    @Mock
    private NotificationPublisher notificationPublisher;

    @Mock
    private UserPreferencesService userPreferencesService;

    @Mock
    private FollowRequestService followRequestService;

    @Mock
    private BlockedUserContext blockedUserContext;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        followService = new FollowServiceImpl(
                followRepository,
                followRequestRepository,
                userBlockRepository,
                playgroundUserService,
                notificationPublisher,
                userPreferencesService,
                followRequestService);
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
            PlaygroundUser principalUser = createUser("user-a");

            when(playgroundUserService.getUserStrict(eq("user-a"), any(PlaygroundPrincipal.class)))
                    .thenReturn(principalUser);
            when(playgroundUserService.getUserStrict(eq("user-b"), any(PlaygroundPrincipal.class)))
                    .thenThrow(new ResourceNotFoundException("user", "id", "user-b"));

            assertThatThrownBy(() -> followService.followUser("user-b", principal))
                    .isInstanceOf(ResourceNotFoundException.class);

            verify(followRepository, never()).save(any(Follow.class));
        }

        @Test
        void eitherUserBlocked_throwsAccessDeniedException() {
            PlaygroundPrincipal principal = createPrincipal("user-a");
            PlaygroundUser principalUser = createUser("user-a");
            PlaygroundUser targetUser = createUser("user-b");

            when(playgroundUserService.getUserStrict(eq("user-a"), any(PlaygroundPrincipal.class)))
                    .thenReturn(principalUser);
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
            PlaygroundUser principalUser = createUser("user-a");
            PlaygroundUser targetUser = createUser("user-b");
            Follow existingFollow = createFollow("user-a", "user-b");

            when(playgroundUserService.getUserStrict(eq("user-a"), any(PlaygroundPrincipal.class)))
                    .thenReturn(principalUser);
            when(playgroundUserService.getUserStrict(eq("user-b"), any(PlaygroundPrincipal.class)))
                    .thenReturn(targetUser);
            when(userBlockRepository.existsByBlockerIdAndBlockedIdOrBlockerIdAndBlockedId(
                            "user-a", "user-b", "user-b", "user-a"))
                    .thenReturn(false);
            when(followRepository.findByFollowerIdAndFollowingId("user-a", "user-b"))
                    .thenReturn(Optional.of(existingFollow));

            FollowUserResult result = followService.followUser("user-b", principal);

            assertThat(result).isInstanceOf(FollowUserResult.InstantFollow.class);
            assertThat(((FollowUserResult.InstantFollow) result).follow()).isSameAs(existingFollow);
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
            when(userPreferencesService.getByUserId("user-b")).thenReturn(createPublicPrefs());
            when(followRepository.save(any(Follow.class))).thenReturn(savedFollow);

            FollowUserResult result = followService.followUser("user-b", principal);

            assertThat(result).isInstanceOf(FollowUserResult.InstantFollow.class);
            assertThat(((FollowUserResult.InstantFollow) result).follow()).isSameAs(savedFollow);
            verify(followRepository).save(any(Follow.class));

            ArgumentCaptor<CreateNotificationRequest> captor = ArgumentCaptor.forClass(CreateNotificationRequest.class);
            verify(notificationPublisher).publish(captor.capture());
            CreateNotificationRequest published = captor.getValue();
            assertThat(published.getTemplate()).isEqualTo(NotificationTemplate.NEW_FOLLOWER);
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
            when(userPreferencesService.getByUserId("user-b")).thenReturn(createPublicPrefs());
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

        @Test
        void privateTarget_createsFollowRequest() {
            PlaygroundPrincipal principal = createPrincipal("user-a");
            PlaygroundUser principalUser = createUser("user-a");
            PlaygroundUser targetUser = createUser("user-b");
            FollowRequest savedRequest = createFollowRequest(1L, principalUser, targetUser);

            when(playgroundUserService.getUserStrict(eq("user-a"), any())).thenReturn(principalUser);
            when(playgroundUserService.getUserStrict(eq("user-b"), any())).thenReturn(targetUser);
            when(userBlockRepository.existsByBlockerIdAndBlockedIdOrBlockerIdAndBlockedId(
                            "user-a", "user-b", "user-b", "user-a"))
                    .thenReturn(false);
            when(followRepository.findByFollowerIdAndFollowingId("user-a", "user-b"))
                    .thenReturn(Optional.empty());
            when(userPreferencesService.getByUserId("user-b")).thenReturn(createPrivatePrefs());
            when(followRequestRepository.findByRequesterIdAndTargetId("user-a", "user-b"))
                    .thenReturn(Optional.empty());
            when(followRequestService.create(principalUser, targetUser))
                    .thenReturn(new FollowRequestService.CreateFollowRequestResult.RequestCreated(savedRequest));

            FollowUserResult result = followService.followUser("user-b", principal);

            assertThat(result).isInstanceOf(FollowUserResult.RequestSent.class);
            assertThat(((FollowUserResult.RequestSent) result).followRequest()).isSameAs(savedRequest);
        }

        @Test
        void privateTarget_alreadyRequested_returnsAlreadyExists() {
            PlaygroundPrincipal principal = createPrincipal("user-a");
            PlaygroundUser principalUser = createUser("user-a");
            PlaygroundUser targetUser = createUser("user-b");
            FollowRequest existingRequest = createFollowRequest(1L, principalUser, targetUser);

            when(playgroundUserService.getUserStrict(eq("user-a"), any())).thenReturn(principalUser);
            when(playgroundUserService.getUserStrict(eq("user-b"), any())).thenReturn(targetUser);
            when(userBlockRepository.existsByBlockerIdAndBlockedIdOrBlockerIdAndBlockedId(
                            "user-a", "user-b", "user-b", "user-a"))
                    .thenReturn(false);
            when(followRepository.findByFollowerIdAndFollowingId("user-a", "user-b"))
                    .thenReturn(Optional.empty());
            when(userPreferencesService.getByUserId("user-b")).thenReturn(createPrivatePrefs());
            when(followRequestRepository.findByRequesterIdAndTargetId("user-a", "user-b"))
                    .thenReturn(Optional.of(existingRequest));

            FollowUserResult result = followService.followUser("user-b", principal);

            assertThat(result).isInstanceOf(FollowUserResult.RequestAlreadyExists.class);
            assertThat(((FollowUserResult.RequestAlreadyExists) result).followRequest())
                    .isSameAs(existingRequest);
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
    // blockUser
    // -------------------------------------------------------------------------

    @Nested
    class BlockUser {

        @Test
        void selfBlock_throwsSelfActionException() {
            PlaygroundPrincipal principal = createPrincipal("user-a");

            assertThatThrownBy(() -> followService.blockUser("user-a", principal))
                    .isInstanceOf(SelfActionException.class)
                    .hasMessage("Cannot block yourself");

            verify(userBlockRepository, never()).save(any(UserBlock.class));
        }

        @Test
        void successfulBlock_deletesFollowsAndCreatesBlock() {
            PlaygroundPrincipal principal = createPrincipal("user-a");
            PlaygroundUser targetUser = createUser("user-b");
            PlaygroundUser principalUser = createUser("user-a");
            UserBlock savedBlock = createUserBlock("user-a", "user-b");

            when(playgroundUserService.getUserStrict(eq("user-b"), any(PlaygroundPrincipal.class)))
                    .thenReturn(targetUser);
            when(playgroundUserService.getUserStrict(eq("user-a"), any(PlaygroundPrincipal.class)))
                    .thenReturn(principalUser);
            when(userBlockRepository.findByBlockerIdAndBlockedId("user-a", "user-b"))
                    .thenReturn(Optional.empty());
            when(userBlockRepository.save(any(UserBlock.class))).thenReturn(savedBlock);

            UserBlock result = followService.blockUser("user-b", principal);

            assertThat(result).isSameAs(savedBlock);
            verify(followRepository)
                    .deleteByFollowerIdAndFollowingIdOrFollowerIdAndFollowingId("user-a", "user-b", "user-b", "user-a");
            verify(userBlockRepository).save(any(UserBlock.class));
        }

        @Test
        void alreadyBlocked_returnsExisting() {
            PlaygroundPrincipal principal = createPrincipal("user-a");
            PlaygroundUser targetUser = createUser("user-b");
            UserBlock existingBlock = createUserBlock("user-a", "user-b");

            when(playgroundUserService.getUserStrict(eq("user-b"), any(PlaygroundPrincipal.class)))
                    .thenReturn(targetUser);
            when(userBlockRepository.findByBlockerIdAndBlockedId("user-a", "user-b"))
                    .thenReturn(Optional.of(existingBlock));

            UserBlock result = followService.blockUser("user-b", principal);

            assertThat(result).isSameAs(existingBlock);
            verify(userBlockRepository, never()).save(any(UserBlock.class));
        }

        @Test
        void mutualBlock_allowed() {
            PlaygroundPrincipal principal = createPrincipal("user-a");
            PlaygroundUser targetUser = createUser("user-b");
            PlaygroundUser principalUser = createUser("user-a");
            UserBlock savedBlock = createUserBlock("user-a", "user-b");

            when(playgroundUserService.getUserStrict(eq("user-b"), any(PlaygroundPrincipal.class)))
                    .thenReturn(targetUser);
            when(playgroundUserService.getUserStrict(eq("user-a"), any(PlaygroundPrincipal.class)))
                    .thenReturn(principalUser);
            // target has already blocked principal, but we do NOT check this
            when(userBlockRepository.findByBlockerIdAndBlockedId("user-a", "user-b"))
                    .thenReturn(Optional.empty());
            when(userBlockRepository.save(any(UserBlock.class))).thenReturn(savedBlock);

            UserBlock result = followService.blockUser("user-b", principal);

            assertThat(result).isSameAs(savedBlock);
            verify(userBlockRepository).save(any(UserBlock.class));
        }

        @Test
        void blockUser_deletesPendingRequests() {
            PlaygroundPrincipal principal = createPrincipal("user-a");
            PlaygroundUser targetUser = createUser("user-b");
            PlaygroundUser principalUser = createUser("user-a");
            UserBlock savedBlock = createUserBlock("user-a", "user-b");

            when(playgroundUserService.getUserStrict(eq("user-b"), any())).thenReturn(targetUser);
            when(playgroundUserService.getUserStrict(eq("user-a"), any())).thenReturn(principalUser);
            when(userBlockRepository.findByBlockerIdAndBlockedId("user-a", "user-b"))
                    .thenReturn(Optional.empty());
            when(userBlockRepository.save(any(UserBlock.class))).thenReturn(savedBlock);

            followService.blockUser("user-b", principal);

            verify(followRequestRepository)
                    .deleteByRequesterIdAndTargetIdOrRequesterIdAndTargetId("user-a", "user-b", "user-b", "user-a");
        }
    }

    // -------------------------------------------------------------------------
    // unblockUser
    // -------------------------------------------------------------------------

    @Nested
    class UnblockUser {

        @Test
        void blockNotFound_throwsResourceNotFoundException() {
            PlaygroundPrincipal principal = createPrincipal("user-a");

            when(userBlockRepository.findByBlockerIdAndBlockedId("user-a", "user-b"))
                    .thenReturn(Optional.empty());

            assertThatThrownBy(() -> followService.unblockUser("user-b", principal))
                    .isInstanceOf(ResourceNotFoundException.class);

            verify(userBlockRepository, never()).delete(any(UserBlock.class));
        }

        @Test
        void successfulUnblock_deletesBlock() {
            PlaygroundPrincipal principal = createPrincipal("user-a");
            UserBlock existingBlock = createUserBlock("user-a", "user-b");

            when(userBlockRepository.findByBlockerIdAndBlockedId("user-a", "user-b"))
                    .thenReturn(Optional.of(existingBlock));

            followService.unblockUser("user-b", principal);

            verify(userBlockRepository).delete(existingBlock);
        }
    }

    // -------------------------------------------------------------------------
    // getFollowers
    // -------------------------------------------------------------------------

    @Nested
    class GetFollowers {

        @Test
        void filtersBlockedUsers() {
            Follow followA = createFollow("user-blocked", "user-target");
            Follow followB = createFollow("user-ok", "user-target");
            Window<Follow> window = Window.from(List.of(followA, followB), i -> ScrollPosition.offset(i), false);

            when(followRepository.findByFollowingId(eq("user-target"), any(), any(), any()))
                    .thenReturn(window);
            when(blockedUserContext.getBlockedUserIds()).thenReturn(Set.of("user-blocked"));

            Window<Follow> result =
                    followService.getFollowers("user-target", Scrollable.ofSize(10), blockedUserContext);

            assertThat(result.getContent()).hasSize(1);
            assertThat(result.getContent().get(0).getFollower().getId()).isEqualTo("user-ok");
        }
    }

    // -------------------------------------------------------------------------
    // batchCounts
    // -------------------------------------------------------------------------

    @Nested
    class BatchCounts {

        @Test
        void batchCountFollowers_convertsCorrectly() {
            List<Object[]> rows = List.of(new Object[] {"user-a", 3L}, new Object[] {"user-b", 5L});
            when(followRepository.countFollowersByFollowingIdIn(Set.of("user-a", "user-b")))
                    .thenReturn(rows);

            Map<String, Long> result = followService.batchCountFollowers(Set.of("user-a", "user-b"));

            assertThat(result).containsEntry("user-a", 3L).containsEntry("user-b", 5L);
        }

        @Test
        void batchCountFollowing_convertsCorrectly() {
            List<Object[]> rows = List.of(new Object[] {"user-c", 7L}, new Object[] {"user-d", 2L});
            when(followRepository.countFollowingByFollowerIdIn(Set.of("user-c", "user-d")))
                    .thenReturn(rows);

            Map<String, Long> result = followService.batchCountFollowing(Set.of("user-c", "user-d"));

            assertThat(result).containsEntry("user-c", 7L).containsEntry("user-d", 2L);
        }
    }

    // -------------------------------------------------------------------------
    // filter and mutual checks
    // -------------------------------------------------------------------------

    @Nested
    class FilterAndMutualChecks {

        @Test
        void filterFollowing_returnsCorrectIds() {
            Follow follow1 = createFollow("viewer", "user-a");
            Follow follow2 = createFollow("viewer", "user-b");
            when(followRepository.findByFollowerIdAndFollowingIdIn("viewer", Set.of("user-a", "user-b", "user-c")))
                    .thenReturn(List.of(follow1, follow2));

            Set<String> result = followService.filterFollowing("viewer", Set.of("user-a", "user-b", "user-c"));

            assertThat(result).containsExactlyInAnyOrder("user-a", "user-b");
        }

        @Test
        void filterFollowers_returnsCorrectIds() {
            Follow follow1 = createFollow("user-x", "viewer");
            Follow follow2 = createFollow("user-y", "viewer");
            when(followRepository.findByFollowingIdAndFollowerIdIn("viewer", Set.of("user-x", "user-y", "user-z")))
                    .thenReturn(List.of(follow1, follow2));

            Set<String> result = followService.filterFollowers("viewer", Set.of("user-x", "user-y", "user-z"));

            assertThat(result).containsExactlyInAnyOrder("user-x", "user-y");
        }

        @Test
        void areMutualFollows_bothDirections() {
            when(followRepository.existsByFollowerIdAndFollowingId("user-a", "user-b"))
                    .thenReturn(true);
            when(followRepository.existsByFollowerIdAndFollowingId("user-b", "user-a"))
                    .thenReturn(true);

            assertThat(followService.areMutualFollows("user-a", "user-b")).isTrue();
        }

        @Test
        void areMutualFollows_oneDirection_returnsFalse() {
            when(followRepository.existsByFollowerIdAndFollowingId("user-a", "user-b"))
                    .thenReturn(true);
            when(followRepository.existsByFollowerIdAndFollowingId("user-b", "user-a"))
                    .thenReturn(false);

            assertThat(followService.areMutualFollows("user-a", "user-b")).isFalse();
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

    private UserBlock createUserBlock(String blockerId, String blockedId) {
        PlaygroundUser blocker = createUser(blockerId);
        PlaygroundUser blocked = createUser(blockedId);
        UserBlock userBlock = new UserBlock();
        userBlock.setBlocker(blocker);
        userBlock.setBlocked(blocked);
        return userBlock;
    }

    private UserPreferences createPublicPrefs() {
        UserPreferences prefs = new UserPreferences();
        prefs.setProfileVisibility(ProfileVisibility.PUBLIC);
        return prefs;
    }

    private UserPreferences createPrivatePrefs() {
        UserPreferences prefs = new UserPreferences();
        prefs.setProfileVisibility(ProfileVisibility.PRIVATE);
        return prefs;
    }

    private FollowRequest createFollowRequest(Long id, PlaygroundUser requester, PlaygroundUser target) {
        FollowRequest request = new FollowRequest();
        request.setId(id);
        request.setRequester(requester);
        request.setTarget(target);
        return request;
    }
}
