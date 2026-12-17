package com.wilton.playground.user.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.user.domain.Follow;
import com.wilton.playground.user.domain.FollowRequest;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.domain.ProfileVisibility;
import com.wilton.playground.user.domain.UserBlock;
import com.wilton.playground.user.exception.SelfActionException;
import com.wilton.playground.user.repository.FollowRepository;
import com.wilton.playground.user.repository.FollowRequestRepository;
import com.wilton.playground.user.repository.UserBlockPairRow;
import com.wilton.playground.user.repository.UserBlockRepository;
import com.wilton.playground.user.repository.UserPreferencesRepository;
import com.wilton.playground.user.service.FollowRequestService;
import com.wilton.playground.user.service.FollowService;
import com.wilton.playground.user.service.FollowService.FollowUserResult;
import com.wilton.playground.user.service.PlaygroundUserService;
import com.wilton.playground.user.service.UserPairLock;
import com.wilton.playground.user.service.dto.UnfollowResult;
import com.wilton.playground.user.service.dto.event.NewFollowerEvent;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.security.access.AccessDeniedException;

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
    private ApplicationEventPublisher applicationEventPublisher;

    @Mock
    private UserPreferencesRepository userPreferencesRepository;

    @Mock
    private FollowRequestService followRequestService;

    @Mock
    private UserPairLock userPairLock;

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
                applicationEventPublisher,
                userPreferencesRepository,
                followRequestService,
                userPairLock);
    }

    @Nested
    class FollowUser {

        @Test
        void selfFollow_throwsSelfActionException() {
            PlaygroundPrincipal principal = TestConstants.principal(1L);

            assertThatThrownBy(() -> followService.followUser(1L, principal))
                    .isInstanceOf(SelfActionException.class)
                    .hasMessage("Cannot follow yourself");

            verify(followRepository, never()).save(any(Follow.class));
        }

        @Test
        void targetNotFound_throwsResourceNotFoundException() {
            PlaygroundPrincipal principal = TestConstants.principal(1L);
            PlaygroundUser principalUser = createUser(1L);

            when(playgroundUserService.getUserStrict(eq(1L), any(PlaygroundPrincipal.class)))
                    .thenReturn(principalUser);
            when(playgroundUserService.getUserStrict(eq(2L), any(PlaygroundPrincipal.class)))
                    .thenThrow(new ResourceNotFoundException("user", "id", 2L));

            assertThatThrownBy(() -> followService.followUser(2L, principal))
                    .isInstanceOf(ResourceNotFoundException.class);

            verify(followRepository, never()).save(any(Follow.class));
        }

        @Test
        void eitherUserBlocked_throwsAccessDeniedException() {
            PlaygroundPrincipal principal = TestConstants.principal(1L);
            PlaygroundUser principalUser = createUser(1L);
            PlaygroundUser targetUser = createUser(2L);

            when(playgroundUserService.getUserStrict(eq(1L), any(PlaygroundPrincipal.class)))
                    .thenReturn(principalUser);
            when(playgroundUserService.getUserStrict(eq(2L), any(PlaygroundPrincipal.class)))
                    .thenReturn(targetUser);
            when(userBlockRepository.existsByBlocker_IdAndBlocked_IdOrBlocker_IdAndBlocked_Id(1L, 2L, 2L, 1L))
                    .thenReturn(true);

            assertThatThrownBy(() -> followService.followUser(2L, principal))
                    .isInstanceOf(AccessDeniedException.class)
                    .hasMessage("Cannot follow: one of the users has blocked the other");

            verify(followRepository, never()).save(any(Follow.class));
        }

        @Test
        void alreadyFollowing_returnsExisting() {
            PlaygroundPrincipal principal = TestConstants.principal(1L);
            PlaygroundUser principalUser = createUser(1L);
            PlaygroundUser targetUser = createUser(2L);
            Follow existingFollow = createFollow(1L, 2L);

            when(playgroundUserService.getUserStrict(eq(1L), any(PlaygroundPrincipal.class)))
                    .thenReturn(principalUser);
            when(playgroundUserService.getUserStrict(eq(2L), any(PlaygroundPrincipal.class)))
                    .thenReturn(targetUser);
            when(userBlockRepository.existsByBlocker_IdAndBlocked_IdOrBlocker_IdAndBlocked_Id(1L, 2L, 2L, 1L))
                    .thenReturn(false);
            when(followRepository.findByFollower_IdAndFollowing_Id(1L, 2L)).thenReturn(Optional.of(existingFollow));

            FollowUserResult result = followService.followUser(2L, principal);

            assertThat(result).isInstanceOf(FollowUserResult.InstantFollow.class);
            assertThat(((FollowUserResult.InstantFollow) result).follow()).isSameAs(existingFollow);
            verify(followRepository, never()).save(any(Follow.class));
            verify(applicationEventPublisher, never()).publishEvent(any(NewFollowerEvent.class));
        }

        @Test
        void successfulFollow_createsAndPublishesNotification() {
            PlaygroundPrincipal principal = TestConstants.principal(1L);
            PlaygroundUser targetUser = createUser(2L);
            PlaygroundUser followerUser = createUser(1L);
            Follow savedFollow = createFollow(1L, 2L);

            when(playgroundUserService.getUserStrict(eq(2L), any(PlaygroundPrincipal.class)))
                    .thenReturn(targetUser);
            when(playgroundUserService.getUserStrict(eq(1L), any(PlaygroundPrincipal.class)))
                    .thenReturn(followerUser);
            when(userBlockRepository.existsByBlocker_IdAndBlocked_IdOrBlocker_IdAndBlocked_Id(1L, 2L, 2L, 1L))
                    .thenReturn(false);
            when(followRepository.findByFollower_IdAndFollowing_Id(1L, 2L)).thenReturn(Optional.empty());
            when(userPreferencesRepository.findProfileVisibilityForShare(2L))
                    .thenReturn(Optional.of(ProfileVisibility.PUBLIC));
            when(followRepository.save(any(Follow.class))).thenReturn(savedFollow);

            FollowUserResult result = followService.followUser(2L, principal);

            assertThat(result).isInstanceOf(FollowUserResult.InstantFollow.class);
            assertThat(((FollowUserResult.InstantFollow) result).follow()).isSameAs(savedFollow);
            verify(followRepository).save(any(Follow.class));

            ArgumentCaptor<NewFollowerEvent> captor = ArgumentCaptor.forClass(NewFollowerEvent.class);
            verify(applicationEventPublisher).publishEvent(captor.capture());
            NewFollowerEvent published = captor.getValue();
            assertThat(published.recipientId()).isEqualTo(2L);
            assertThat(published.followerId()).isEqualTo(1L);
        }

        @Test
        void followUser_locksBeforeTheBlockCheck() {
            PlaygroundPrincipal principal = TestConstants.principal(1L);
            when(playgroundUserService.getUserStrict(eq(1L), any())).thenReturn(createUser(1L));
            when(playgroundUserService.getUserStrict(eq(2L), any())).thenReturn(createUser(2L));
            when(userBlockRepository.existsByBlocker_IdAndBlocked_IdOrBlocker_IdAndBlocked_Id(1L, 2L, 2L, 1L))
                    .thenReturn(true);

            assertThatThrownBy(() -> followService.followUser(2L, principal)).isInstanceOf(AccessDeniedException.class);

            InOrder order = inOrder(userPairLock, userBlockRepository);
            order.verify(userPairLock).lock(1L, 2L);
            order.verify(userBlockRepository).existsByBlocker_IdAndBlocked_IdOrBlocker_IdAndBlocked_Id(1L, 2L, 2L, 1L);
        }

        @Test
        void followUser_readsVisibilityForShareAfterTheLock_noOtherPreferencesRead() {
            PlaygroundPrincipal principal = TestConstants.principal(1L);
            PlaygroundUser principalUser = createUser(1L);
            PlaygroundUser publicTarget = createUser(2L);
            PlaygroundUser privateTarget = createUser(3L);
            when(playgroundUserService.getUserStrict(eq(1L), any())).thenReturn(principalUser);
            when(playgroundUserService.getUserStrict(eq(2L), any())).thenReturn(publicTarget);
            when(playgroundUserService.getUserStrict(eq(3L), any())).thenReturn(privateTarget);
            when(followRepository.findByFollower_IdAndFollowing_Id(eq(1L), any()))
                    .thenReturn(Optional.empty());
            when(followRepository.save(any(Follow.class))).thenReturn(createFollow(1L, 2L));
            when(userPreferencesRepository.findProfileVisibilityForShare(2L))
                    .thenReturn(Optional.of(ProfileVisibility.PUBLIC));
            when(userPreferencesRepository.findProfileVisibilityForShare(3L))
                    .thenReturn(Optional.of(ProfileVisibility.PRIVATE));
            when(followRequestRepository.findByRequester_IdAndTarget_Id(1L, 3L)).thenReturn(Optional.empty());
            when(followRequestService.create(principalUser, privateTarget))
                    .thenReturn(createFollowRequest(1L, principalUser, privateTarget));

            followService.followUser(2L, principal);
            followService.followUser(3L, principal);

            InOrder order = inOrder(userPairLock, userPreferencesRepository);
            order.verify(userPairLock).lock(1L, 2L);
            order.verify(userPreferencesRepository).findProfileVisibilityForShare(2L);
            order.verify(userPairLock).lock(1L, 3L);
            order.verify(userPreferencesRepository).findProfileVisibilityForShare(3L);
            verifyNoMoreInteractions(userPreferencesRepository);
        }

        @Test
        void privateTarget_createsFollowRequest() {
            PlaygroundPrincipal principal = TestConstants.principal(1L);
            PlaygroundUser principalUser = createUser(1L);
            PlaygroundUser targetUser = createUser(2L);
            FollowRequest savedRequest = createFollowRequest(1L, principalUser, targetUser);

            when(playgroundUserService.getUserStrict(eq(1L), any())).thenReturn(principalUser);
            when(playgroundUserService.getUserStrict(eq(2L), any())).thenReturn(targetUser);
            when(userBlockRepository.existsByBlocker_IdAndBlocked_IdOrBlocker_IdAndBlocked_Id(1L, 2L, 2L, 1L))
                    .thenReturn(false);
            when(followRepository.findByFollower_IdAndFollowing_Id(1L, 2L)).thenReturn(Optional.empty());
            when(userPreferencesRepository.findProfileVisibilityForShare(2L))
                    .thenReturn(Optional.of(ProfileVisibility.PRIVATE));
            when(followRequestRepository.findByRequester_IdAndTarget_Id(1L, 2L)).thenReturn(Optional.empty());
            when(followRequestService.create(principalUser, targetUser)).thenReturn(savedRequest);

            FollowUserResult result = followService.followUser(2L, principal);

            assertThat(result).isInstanceOf(FollowUserResult.RequestSent.class);
            assertThat(((FollowUserResult.RequestSent) result).followRequest()).isSameAs(savedRequest);
        }

        @Test
        void privateTarget_alreadyRequested_returnsAlreadyExists() {
            PlaygroundPrincipal principal = TestConstants.principal(1L);
            PlaygroundUser principalUser = createUser(1L);
            PlaygroundUser targetUser = createUser(2L);
            FollowRequest existingRequest = createFollowRequest(1L, principalUser, targetUser);

            when(playgroundUserService.getUserStrict(eq(1L), any())).thenReturn(principalUser);
            when(playgroundUserService.getUserStrict(eq(2L), any())).thenReturn(targetUser);
            when(userBlockRepository.existsByBlocker_IdAndBlocked_IdOrBlocker_IdAndBlocked_Id(1L, 2L, 2L, 1L))
                    .thenReturn(false);
            when(followRepository.findByFollower_IdAndFollowing_Id(1L, 2L)).thenReturn(Optional.empty());
            when(userPreferencesRepository.findProfileVisibilityForShare(2L))
                    .thenReturn(Optional.of(ProfileVisibility.PRIVATE));
            when(followRequestRepository.findByRequester_IdAndTarget_Id(1L, 2L))
                    .thenReturn(Optional.of(existingRequest));

            FollowUserResult result = followService.followUser(2L, principal);

            assertThat(result).isInstanceOf(FollowUserResult.RequestAlreadyExists.class);
            assertThat(((FollowUserResult.RequestAlreadyExists) result).followRequest())
                    .isSameAs(existingRequest);
        }
    }

    @Nested
    class UnfollowUser {

        @Test
        void selfUnfollow_throwsSelfActionException() {
            PlaygroundPrincipal principal = TestConstants.principal(1L);

            assertThatThrownBy(() -> followService.unfollowUser(1L, principal))
                    .isInstanceOf(SelfActionException.class)
                    .hasMessage("Cannot unfollow yourself");
        }

        @Test
        void targetNotFound_throwsResourceNotFoundException() {
            PlaygroundPrincipal principal = TestConstants.principal(1L);

            when(playgroundUserService.getUserStrict(eq(2L), any(PlaygroundPrincipal.class)))
                    .thenThrow(new ResourceNotFoundException("user", "id", 2L));

            assertThatThrownBy(() -> followService.unfollowUser(2L, principal))
                    .isInstanceOf(ResourceNotFoundException.class);
        }

        @Test
        void notFollowing_returnsEmpty() {
            PlaygroundPrincipal principal = TestConstants.principal(1L);
            PlaygroundUser targetUser = createUser(2L);

            when(playgroundUserService.getUserStrict(eq(2L), any(PlaygroundPrincipal.class)))
                    .thenReturn(targetUser);
            when(followRepository.findByFollower_IdAndFollowing_Id(1L, 2L)).thenReturn(Optional.empty());

            Optional<UnfollowResult> result = followService.unfollowUser(2L, principal);

            assertThat(result).isEmpty();
            verify(followRepository, never()).delete(any(Follow.class));
        }

        @Test
        void followingNotMutual_returnsResultWithFalse() {
            PlaygroundPrincipal principal = TestConstants.principal(1L);
            PlaygroundUser targetUser = createUser(2L);
            Follow follow = createFollow(1L, 2L);

            when(playgroundUserService.getUserStrict(eq(2L), any(PlaygroundPrincipal.class)))
                    .thenReturn(targetUser);
            when(followRepository.findByFollower_IdAndFollowing_Id(1L, 2L)).thenReturn(Optional.of(follow));
            when(followRepository.existsByFollower_IdAndFollowing_Id(2L, 1L)).thenReturn(false);

            Optional<UnfollowResult> result = followService.unfollowUser(2L, principal);

            assertThat(result).isPresent();
            assertThat(result.get().deletedFollow()).isSameAs(follow);
            assertThat(result.get().wasMutualFollow()).isFalse();
            verify(followRepository).delete(follow);
        }

        @Test
        void mutualFollow_returnsResultWithTrue() {
            PlaygroundPrincipal principal = TestConstants.principal(1L);
            PlaygroundUser targetUser = createUser(2L);
            Follow follow = createFollow(1L, 2L);

            when(playgroundUserService.getUserStrict(eq(2L), any(PlaygroundPrincipal.class)))
                    .thenReturn(targetUser);
            when(followRepository.findByFollower_IdAndFollowing_Id(1L, 2L)).thenReturn(Optional.of(follow));
            when(followRepository.existsByFollower_IdAndFollowing_Id(2L, 1L)).thenReturn(true);

            Optional<UnfollowResult> result = followService.unfollowUser(2L, principal);

            assertThat(result).isPresent();
            assertThat(result.get().deletedFollow()).isSameAs(follow);
            assertThat(result.get().wasMutualFollow()).isTrue();
            verify(followRepository).delete(follow);
        }
    }

    @Nested
    class RemoveFollower {

        @Test
        void selfRemove_throwsSelfActionException() {
            PlaygroundPrincipal principal = TestConstants.principal(1L);

            assertThatThrownBy(() -> followService.removeFollower(1L, principal))
                    .isInstanceOf(SelfActionException.class)
                    .hasMessage("Cannot remove yourself as a follower");
        }

        @Test
        void notFollower_returnsEmpty() {
            PlaygroundPrincipal principal = TestConstants.principal(1L);

            when(followRepository.findByFollower_IdAndFollowing_Id(2L, 1L)).thenReturn(Optional.empty());

            Optional<Follow> result = followService.removeFollower(2L, principal);

            assertThat(result).isEmpty();
            verify(followRepository, never()).delete(any(Follow.class));
        }

        @Test
        void successfulRemoval_deletesFollow() {
            PlaygroundPrincipal principal = TestConstants.principal(1L);
            Follow follow = createFollow(2L, 1L);

            when(followRepository.findByFollower_IdAndFollowing_Id(2L, 1L)).thenReturn(Optional.of(follow));

            Optional<Follow> result = followService.removeFollower(2L, principal);

            assertThat(result).isPresent();
            assertThat(result.get()).isSameAs(follow);
            verify(followRepository).delete(follow);
        }
    }

    @Nested
    class BlockUser {

        @Test
        void selfBlock_throwsSelfActionException() {
            PlaygroundPrincipal principal = TestConstants.principal(1L);

            assertThatThrownBy(() -> followService.blockUser(1L, principal))
                    .isInstanceOf(SelfActionException.class)
                    .hasMessage("Cannot block yourself");

            verify(userBlockRepository, never()).save(any(UserBlock.class));
        }

        @Test
        void successfulBlock_deletesFollowsAndCreatesBlock() {
            PlaygroundPrincipal principal = TestConstants.principal(1L);
            PlaygroundUser targetUser = createUser(2L);
            PlaygroundUser principalUser = createUser(1L);
            UserBlock savedBlock = createUserBlock(1L, 2L);

            when(playgroundUserService.getUserStrict(eq(2L), any(PlaygroundPrincipal.class)))
                    .thenReturn(targetUser);
            when(playgroundUserService.getUserStrict(eq(1L), any(PlaygroundPrincipal.class)))
                    .thenReturn(principalUser);
            when(userBlockRepository.findByBlocker_IdAndBlocked_Id(1L, 2L)).thenReturn(Optional.empty());
            when(userBlockRepository.save(any(UserBlock.class))).thenReturn(savedBlock);

            UserBlock result = followService.blockUser(2L, principal);

            assertThat(result).isSameAs(savedBlock);
            verify(followRepository).deleteByFollower_IdAndFollowing_IdOrFollower_IdAndFollowing_Id(1L, 2L, 2L, 1L);
            verify(userBlockRepository).save(any(UserBlock.class));
        }

        @Test
        void alreadyBlocked_returnsExisting() {
            PlaygroundPrincipal principal = TestConstants.principal(1L);
            PlaygroundUser targetUser = createUser(2L);
            UserBlock existingBlock = createUserBlock(1L, 2L);

            when(playgroundUserService.getUserStrict(eq(2L), any(PlaygroundPrincipal.class)))
                    .thenReturn(targetUser);
            when(userBlockRepository.findByBlocker_IdAndBlocked_Id(1L, 2L)).thenReturn(Optional.of(existingBlock));

            UserBlock result = followService.blockUser(2L, principal);

            assertThat(result).isSameAs(existingBlock);
            verify(userBlockRepository, never()).save(any(UserBlock.class));
        }

        @Test
        void mutualBlock_allowed() {
            PlaygroundPrincipal principal = TestConstants.principal(1L);
            PlaygroundUser targetUser = createUser(2L);
            PlaygroundUser principalUser = createUser(1L);
            UserBlock savedBlock = createUserBlock(1L, 2L);

            when(playgroundUserService.getUserStrict(eq(2L), any(PlaygroundPrincipal.class)))
                    .thenReturn(targetUser);
            when(playgroundUserService.getUserStrict(eq(1L), any(PlaygroundPrincipal.class)))
                    .thenReturn(principalUser);
            when(userBlockRepository.findByBlocker_IdAndBlocked_Id(1L, 2L)).thenReturn(Optional.empty());
            when(userBlockRepository.save(any(UserBlock.class))).thenReturn(savedBlock);

            UserBlock result = followService.blockUser(2L, principal);

            assertThat(result).isSameAs(savedBlock);
            verify(userBlockRepository).save(any(UserBlock.class));
        }

        @Test
        void blockUser_deletesPendingRequests() {
            PlaygroundPrincipal principal = TestConstants.principal(1L);
            PlaygroundUser targetUser = createUser(2L);
            PlaygroundUser principalUser = createUser(1L);
            UserBlock savedBlock = createUserBlock(1L, 2L);

            when(playgroundUserService.getUserStrict(eq(2L), any())).thenReturn(targetUser);
            when(playgroundUserService.getUserStrict(eq(1L), any())).thenReturn(principalUser);
            when(userBlockRepository.findByBlocker_IdAndBlocked_Id(1L, 2L)).thenReturn(Optional.empty());
            when(userBlockRepository.save(any(UserBlock.class))).thenReturn(savedBlock);

            followService.blockUser(2L, principal);

            verify(followRequestRepository).deleteByRequester_IdAndTarget_IdOrRequester_IdAndTarget_Id(1L, 2L, 2L, 1L);
        }

        @Test
        void blockUser_locksBeforeTheDeletes() {
            PlaygroundPrincipal principal = TestConstants.principal(1L);
            when(playgroundUserService.getUserStrict(eq(2L), any())).thenReturn(createUser(2L));
            when(playgroundUserService.getUserStrict(eq(1L), any())).thenReturn(createUser(1L));
            when(userBlockRepository.findByBlocker_IdAndBlocked_Id(1L, 2L)).thenReturn(Optional.empty());
            when(userBlockRepository.save(any(UserBlock.class))).thenReturn(createUserBlock(1L, 2L));

            followService.blockUser(2L, principal);

            InOrder order = inOrder(userPairLock, followRepository, followRequestRepository, userBlockRepository);
            order.verify(userPairLock).lock(1L, 2L);
            order.verify(followRepository)
                    .deleteByFollower_IdAndFollowing_IdOrFollower_IdAndFollowing_Id(1L, 2L, 2L, 1L);
            order.verify(followRequestRepository)
                    .deleteByRequester_IdAndTarget_IdOrRequester_IdAndTarget_Id(1L, 2L, 2L, 1L);
            order.verify(userBlockRepository).save(any(UserBlock.class));
        }
    }

    @Nested
    class UnblockUser {

        @Test
        void blockNotFound_throwsResourceNotFoundException() {
            PlaygroundPrincipal principal = TestConstants.principal(1L);

            when(userBlockRepository.findByBlocker_IdAndBlocked_Id(1L, 2L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> followService.unblockUser(2L, principal))
                    .isInstanceOf(ResourceNotFoundException.class);

            verify(userBlockRepository, never()).delete(any(UserBlock.class));
        }

        @Test
        void successfulUnblock_deletesBlock() {
            PlaygroundPrincipal principal = TestConstants.principal(1L);
            UserBlock existingBlock = createUserBlock(1L, 2L);

            when(userBlockRepository.findByBlocker_IdAndBlocked_Id(1L, 2L)).thenReturn(Optional.of(existingBlock));

            followService.unblockUser(2L, principal);

            verify(userBlockRepository).delete(existingBlock);
        }
    }

    @Nested
    class GetFollowers {

        @Test
        void filtersBlockedUsers() {
            Follow followA = createFollow(20L, 30L);
            Follow followB = createFollow(40L, 30L);
            Window<Follow> window = Window.from(List.of(followA, followB), i -> ScrollPosition.offset(i), false);

            when(followRepository.findByFollowing_Id(eq(30L), any(), any(), any()))
                    .thenReturn(window);
            when(blockedUserContext.getBlockedUserIds()).thenReturn(Set.of(20L));

            Window<Follow> result = followService.getFollowers(30L, Scrollable.ofSize(10), blockedUserContext);

            assertThat(result.getContent()).hasSize(1);
            assertThat(result.getContent().get(0).getFollower().getId()).isEqualTo(40L);
        }
    }

    @Nested
    class BatchCounts {

        @Test
        void batchCountFollowers_convertsCorrectly() {
            List<Object[]> rows = List.of(new Object[] {1L, 3L}, new Object[] {2L, 5L});
            when(followRepository.countFollowersByFollowingIdIn(Set.of(1L, 2L))).thenReturn(rows);

            Map<Long, Long> result = followService.batchCountFollowers(Set.of(1L, 2L));

            assertThat(result).containsEntry(1L, 3L).containsEntry(2L, 5L);
        }

        @Test
        void batchCountFollowing_convertsCorrectly() {
            List<Object[]> rows = List.of(new Object[] {3L, 7L}, new Object[] {4L, 2L});
            when(followRepository.countFollowingByFollowerIdIn(Set.of(3L, 4L))).thenReturn(rows);

            Map<Long, Long> result = followService.batchCountFollowing(Set.of(3L, 4L));

            assertThat(result).containsEntry(3L, 7L).containsEntry(4L, 2L);
        }
    }

    @Nested
    class FilterAndMutualChecks {

        @Test
        void filterFollowing_returnsCorrectIds() {
            Follow follow1 = createFollow(10L, 1L);
            Follow follow2 = createFollow(10L, 2L);
            when(followRepository.findByFollower_IdAndFollowing_IdIn(10L, Set.of(1L, 2L, 3L)))
                    .thenReturn(List.of(follow1, follow2));

            Set<Long> result = followService.filterFollowing(10L, Set.of(1L, 2L, 3L));

            assertThat(result).containsExactlyInAnyOrder(1L, 2L);
        }

        @Test
        void filterFollowers_returnsCorrectIds() {
            Follow follow1 = createFollow(11L, 10L);
            Follow follow2 = createFollow(12L, 10L);
            when(followRepository.findByFollowing_IdAndFollower_IdIn(10L, Set.of(11L, 12L, 13L)))
                    .thenReturn(List.of(follow1, follow2));

            Set<Long> result = followService.filterFollowers(10L, Set.of(11L, 12L, 13L));

            assertThat(result).containsExactlyInAnyOrder(11L, 12L);
        }

        @Test
        void areMutualFollows_bothDirections() {
            when(followRepository.existsByFollower_IdAndFollowing_Id(1L, 2L)).thenReturn(true);
            when(followRepository.existsByFollower_IdAndFollowing_Id(2L, 1L)).thenReturn(true);

            assertThat(followService.areMutualFollows(1L, 2L)).isTrue();
        }

        @Test
        void areMutualFollows_oneDirection_returnsFalse() {
            when(followRepository.existsByFollower_IdAndFollowing_Id(1L, 2L)).thenReturn(true);
            when(followRepository.existsByFollower_IdAndFollowing_Id(2L, 1L)).thenReturn(false);

            assertThat(followService.areMutualFollows(1L, 2L)).isFalse();
        }
    }

    @Nested
    class BlockedAmong {

        private static final Set<Long> USERS = Set.of(30L, 31L);
        private static final Set<Long> OTHERS = Set.of(1L);

        @Test
        void blockedAmong_returnsAUserWhoBlockedAnOther() {
            when(userBlockRepository.findPairsBetween(USERS, OTHERS)).thenReturn(List.of(pairRow(30L, 1L)));

            assertThat(followService.blockedAmong(USERS, OTHERS)).containsExactly(30L);
        }

        @Test
        void blockedAmong_returnsAUserAnOtherBlocked() {
            when(userBlockRepository.findPairsBetween(USERS, OTHERS)).thenReturn(List.of(pairRow(1L, 31L)));

            assertThat(followService.blockedAmong(USERS, OTHERS)).containsExactly(31L);
        }

        @Test
        void blockedAmong_ignoresABlockBetweenTwoUsers() {
            when(userBlockRepository.findPairsBetween(USERS, OTHERS)).thenReturn(List.of(pairRow(30L, 31L)));

            assertThat(followService.blockedAmong(USERS, OTHERS)).isEmpty();
        }

        @Test
        void blockedAmong_emptyInput_runsNoQuery() {
            assertThat(followService.blockedAmong(Set.of(), OTHERS)).isEmpty();
            assertThat(followService.blockedAmong(USERS, Set.of())).isEmpty();

            verifyNoInteractions(userBlockRepository);
        }

        @Nested
        class EditorAddsTheOwner {

            private static final Long OWNER_ID = 1L;
            private static final Long EDITOR_ID = 2L;
            private static final Long ANOTHER_ID = 31L;
            private static final Set<Long> ADDED = Set.of(OWNER_ID, ANOTHER_ID);
            private static final Set<Long> CALLER_AND_OWNER = Set.of(EDITOR_ID, OWNER_ID);

            @Test
            void blockedAmong_ownerInBothSets_blockBetweenEditorAndOwner_returnsTheOwner() {
                when(userBlockRepository.findPairsBetween(ADDED, CALLER_AND_OWNER))
                        .thenReturn(List.of(pairRow(EDITOR_ID, OWNER_ID)));

                assertThat(followService.blockedAmong(ADDED, CALLER_AND_OWNER)).containsExactly(OWNER_ID);
            }

            @Test
            void blockedAmong_ownerInBothSets_blockBetweenAnotherAccountAndOwner_returnsTheOtherAccount() {
                when(userBlockRepository.findPairsBetween(ADDED, CALLER_AND_OWNER))
                        .thenReturn(List.of(pairRow(OWNER_ID, ANOTHER_ID)));

                assertThat(followService.blockedAmong(ADDED, CALLER_AND_OWNER)).containsExactly(ANOTHER_ID);
            }

            @Test
            void blockedAmong_ownerInBothSets_noBlock_returnsNothing() {
                when(userBlockRepository.findPairsBetween(ADDED, CALLER_AND_OWNER))
                        .thenReturn(List.of());

                assertThat(followService.blockedAmong(ADDED, CALLER_AND_OWNER)).isEmpty();
            }
        }
    }

    private PlaygroundUser createUser(Long userId) {
        PlaygroundUser user = new PlaygroundUser();
        user.setId(userId);
        return user;
    }

    private Follow createFollow(Long followerId, Long followingId) {
        PlaygroundUser follower = createUser(followerId);
        PlaygroundUser following = createUser(followingId);
        Follow follow = new Follow();
        follow.setFollower(follower);
        follow.setFollowing(following);
        return follow;
    }

    private UserBlock createUserBlock(Long blockerId, Long blockedId) {
        PlaygroundUser blocker = createUser(blockerId);
        PlaygroundUser blocked = createUser(blockedId);
        UserBlock userBlock = new UserBlock();
        userBlock.setBlocker(blocker);
        userBlock.setBlocked(blocked);
        return userBlock;
    }

    private UserBlockPairRow pairRow(Long blockerId, Long blockedId) {
        return new UserBlockPairRow() {
            @Override
            public Long getBlockerId() {
                return blockerId;
            }

            @Override
            public Long getBlockedId() {
                return blockedId;
            }
        };
    }

    private FollowRequest createFollowRequest(Long id, PlaygroundUser requester, PlaygroundUser target) {
        FollowRequest request = new FollowRequest();
        request.setId(id);
        request.setRequester(requester);
        request.setTarget(target);
        return request;
    }
}
