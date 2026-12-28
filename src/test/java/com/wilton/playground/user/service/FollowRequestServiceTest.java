package com.wilton.playground.user.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.user.domain.Follow;
import com.wilton.playground.user.domain.FollowRequest;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.domain.ProfileVisibility;
import com.wilton.playground.user.repository.FollowRepository;
import com.wilton.playground.user.repository.FollowRequestPairRow;
import com.wilton.playground.user.repository.FollowRequestRepository;
import com.wilton.playground.user.repository.PendingFollowRequestRow;
import com.wilton.playground.user.repository.UserPreferencesRepository;
import com.wilton.playground.user.service.dto.event.BulkFollowRequestApprovedEvent;
import com.wilton.playground.user.service.dto.event.FollowRequestApprovedEvent;
import com.wilton.playground.user.service.dto.event.FollowRequestCancelledEvent;
import com.wilton.playground.user.service.dto.event.FollowRequestReceivedEvent;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.context.ApplicationEventPublisher;

class FollowRequestServiceTest {

    private static final Long REQUESTER_ID = 1L;
    private static final Long TARGET_ID = 2L;
    private static final Long OTHER_ID = 3L;

    private FollowRequestService followRequestService;

    @Mock
    private FollowRequestRepository followRequestRepository;

    @Mock
    private FollowRepository followRepository;

    @Mock
    private UserPreferencesRepository userPreferencesRepository;

    @Mock
    private UserPairLock userPairLock;

    @Mock
    private ApplicationEventPublisher applicationEventPublisher;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        followRequestService = new FollowRequestService(
                followRequestRepository,
                followRepository,
                userPreferencesRepository,
                userPairLock,
                applicationEventPublisher);
    }

    private PlaygroundUser createUser(Long userId) {
        PlaygroundUser user = new PlaygroundUser();
        user.setId(userId);
        return user;
    }

    private FollowRequest createFollowRequest(Long id, PlaygroundUser requester, PlaygroundUser target) {
        FollowRequest request = new FollowRequest();
        request.setId(id);
        request.setRequester(requester);
        request.setTarget(target);
        return request;
    }

    private void pendingRequest() {
        when(followRequestRepository.findPairById(10L)).thenReturn(Optional.of(new FollowRequestPairRow() {
            @Override
            public Long getRequesterId() {
                return REQUESTER_ID;
            }

            @Override
            public Long getTargetId() {
                return TARGET_ID;
            }
        }));
    }

    private static PendingFollowRequestRow row(Long id, Long requesterId) {
        return new PendingFollowRequestRow() {
            @Override
            public Long getId() {
                return id;
            }

            @Override
            public Long getRequesterId() {
                return requesterId;
            }
        };
    }

    @Nested
    class Create {

        @Test
        void createsRequestAndPublishesNotification() {
            PlaygroundUser requester = createUser(REQUESTER_ID);
            PlaygroundUser target = createUser(TARGET_ID);
            FollowRequest savedRequest = createFollowRequest(42L, requester, target);
            when(followRequestRepository.save(any(FollowRequest.class))).thenReturn(savedRequest);

            FollowRequest result = followRequestService.create(requester, target);

            assertThat(result).isSameAs(savedRequest);
            verify(followRepository, never()).save(any(Follow.class));
            verifyNoInteractions(userPreferencesRepository);
            ArgumentCaptor<FollowRequestReceivedEvent> notifCaptor =
                    ArgumentCaptor.forClass(FollowRequestReceivedEvent.class);
            verify(applicationEventPublisher).publishEvent(notifCaptor.capture());
            FollowRequestReceivedEvent event = notifCaptor.getValue();
            assertThat(event.recipientId()).isEqualTo(TARGET_ID);
            assertThat(event.requesterId()).isEqualTo(REQUESTER_ID);
            assertThat(event.requestId()).isEqualTo(42L);
        }
    }

    @Nested
    class Approve {

        @Test
        void approve_locksThenClaims_insertsAndReadsTheFollow() {
            pendingRequest();
            Follow follow = new Follow();
            PlaygroundPrincipal principal = TestConstants.principal(TARGET_ID);
            when(followRequestRepository.deleteForTarget(10L, TARGET_ID)).thenReturn(1);
            when(followRepository.insertIgnoreDuplicate(REQUESTER_ID, TARGET_ID))
                    .thenReturn(1);
            when(followRepository.findByFollower_IdAndFollowing_Id(REQUESTER_ID, TARGET_ID))
                    .thenReturn(Optional.of(follow));

            Follow result = followRequestService.approve(10L, principal);

            assertThat(result).isSameAs(follow);
            InOrder order = inOrder(userPairLock, followRequestRepository, followRepository);
            order.verify(userPairLock).lock(REQUESTER_ID, TARGET_ID);
            order.verify(followRequestRepository).deleteForTarget(10L, TARGET_ID);
            order.verify(followRepository).insertIgnoreDuplicate(REQUESTER_ID, TARGET_ID);
            ArgumentCaptor<FollowRequestApprovedEvent> notifCaptor =
                    ArgumentCaptor.forClass(FollowRequestApprovedEvent.class);
            verify(applicationEventPublisher).publishEvent(notifCaptor.capture());
            assertThat(notifCaptor.getValue().requesterId()).isEqualTo(REQUESTER_ID);
            assertThat(notifCaptor.getValue().approverId()).isEqualTo(TARGET_ID);
        }

        @Test
        void approve_requesterAlreadyFollows_returnsTheFollow_noEvent() {
            pendingRequest();
            Follow follow = new Follow();
            when(followRequestRepository.deleteForTarget(10L, TARGET_ID)).thenReturn(1);
            when(followRepository.insertIgnoreDuplicate(REQUESTER_ID, TARGET_ID))
                    .thenReturn(0);
            when(followRepository.findByFollower_IdAndFollowing_Id(REQUESTER_ID, TARGET_ID))
                    .thenReturn(Optional.of(follow));

            Follow result = followRequestService.approve(10L, TestConstants.principal(TARGET_ID));

            assertThat(result).isSameAs(follow);
            verifyNoInteractions(applicationEventPublisher);
        }

        @Test
        void approve_locksThenClaims_zeroIsNotFound() {
            pendingRequest();
            when(followRequestRepository.deleteForTarget(10L, TARGET_ID)).thenReturn(0);

            assertThatThrownBy(() -> followRequestService.approve(10L, TestConstants.principal(TARGET_ID)))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessage("FollowRequest not found");

            InOrder order = inOrder(userPairLock, followRequestRepository);
            order.verify(userPairLock).lock(REQUESTER_ID, TARGET_ID);
            order.verify(followRequestRepository).deleteForTarget(10L, TARGET_ID);
            verify(followRepository, never()).insertIgnoreDuplicate(any(), any());
            verifyNoInteractions(applicationEventPublisher);
        }

        @Test
        void notFound_throwsResourceNotFound_noLock() {
            when(followRequestRepository.findPairById(99L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> followRequestService.approve(99L, TestConstants.principal(TARGET_ID)))
                    .isInstanceOf(ResourceNotFoundException.class);
            verifyNoInteractions(userPairLock);
        }

        @Test
        void notTarget_throwsResourceNotFound_noLock() {
            pendingRequest();

            assertThatThrownBy(() -> followRequestService.approve(10L, TestConstants.principal(OTHER_ID)))
                    .isInstanceOf(ResourceNotFoundException.class);
            verifyNoInteractions(userPairLock);
        }
    }

    @Nested
    class DeclineAndCancel {

        @Test
        void decline_and_cancel_lockThenClaim() {
            pendingRequest();
            when(followRequestRepository.deleteForTarget(10L, TARGET_ID)).thenReturn(1);
            when(followRequestRepository.deleteForRequester(10L, REQUESTER_ID)).thenReturn(1);

            followRequestService.decline(10L, TestConstants.principal(TARGET_ID));
            followRequestService.cancel(10L, TestConstants.principal(REQUESTER_ID));

            InOrder order = inOrder(userPairLock, followRequestRepository);
            order.verify(userPairLock).lock(REQUESTER_ID, TARGET_ID);
            order.verify(followRequestRepository).deleteForTarget(10L, TARGET_ID);
            order.verify(userPairLock).lock(REQUESTER_ID, TARGET_ID);
            order.verify(followRequestRepository).deleteForRequester(10L, REQUESTER_ID);
            ArgumentCaptor<FollowRequestCancelledEvent> cancelled =
                    ArgumentCaptor.forClass(FollowRequestCancelledEvent.class);
            verify(applicationEventPublisher).publishEvent(cancelled.capture());
            assertThat(cancelled.getValue().targetId()).isEqualTo(TARGET_ID);
            assertThat(cancelled.getValue().requestId()).isEqualTo(10L);
        }

        @Test
        void cancel_claimsZero_notFound_noEvent() {
            pendingRequest();
            when(followRequestRepository.deleteForRequester(10L, REQUESTER_ID)).thenReturn(0);

            assertThatThrownBy(() -> followRequestService.cancel(10L, TestConstants.principal(REQUESTER_ID)))
                    .isInstanceOf(ResourceNotFoundException.class);
            verifyNoInteractions(applicationEventPublisher);
        }

        @Test
        void decline_notTarget_cancel_notRequester_notFound_noLock() {
            pendingRequest();

            assertThatThrownBy(() -> followRequestService.decline(10L, TestConstants.principal(OTHER_ID)))
                    .isInstanceOf(ResourceNotFoundException.class);
            assertThatThrownBy(() -> followRequestService.cancel(10L, TestConstants.principal(OTHER_ID)))
                    .isInstanceOf(ResourceNotFoundException.class);
            verifyNoInteractions(userPairLock);
        }
    }

    @Nested
    class ApproveNextChunk {

        @Test
        void approveNextChunk_fullChunk_readsLocksChecksVisibilityClaimsInsertsInOrder_mayHaveMore() {
            when(followRequestRepository.findChunk(TARGET_ID, 2))
                    .thenReturn(List.of(row(11L, REQUESTER_ID), row(12L, OTHER_ID)));
            when(userPreferencesRepository.findProfileVisibilityForShare(TARGET_ID))
                    .thenReturn(Optional.of(ProfileVisibility.PUBLIC));
            when(followRequestRepository.claimChunk(any(), any())).thenReturn(List.of(REQUESTER_ID, OTHER_ID));
            when(followRepository.insertIgnoreDuplicate(REQUESTER_ID, TARGET_ID))
                    .thenReturn(1);
            when(followRepository.insertIgnoreDuplicate(OTHER_ID, TARGET_ID)).thenReturn(0);

            boolean mayHaveMore = followRequestService.approveNextChunk(TARGET_ID, 2);

            assertThat(mayHaveMore).isTrue();
            InOrder order = inOrder(
                    followRequestRepository,
                    userPairLock,
                    userPreferencesRepository,
                    followRepository,
                    applicationEventPublisher);
            order.verify(followRequestRepository).findChunk(TARGET_ID, 2);
            order.verify(userPairLock).lockAll(TARGET_ID, List.of(REQUESTER_ID, OTHER_ID));
            order.verify(userPreferencesRepository).findProfileVisibilityForShare(TARGET_ID);
            ArgumentCaptor<Long[]> claimedIds = ArgumentCaptor.forClass(Long[].class);
            order.verify(followRequestRepository).claimChunk(eq(TARGET_ID), claimedIds.capture());
            order.verify(followRepository).insertIgnoreDuplicate(REQUESTER_ID, TARGET_ID);
            ArgumentCaptor<BulkFollowRequestApprovedEvent> approved =
                    ArgumentCaptor.forClass(BulkFollowRequestApprovedEvent.class);
            order.verify(applicationEventPublisher).publishEvent(approved.capture());
            assertThat(claimedIds.getValue()).containsExactly(11L, 12L);
            assertThat(approved.getValue().approvals())
                    .usingRecursiveFieldByFieldElementComparatorIgnoringFields("eventId")
                    .containsExactly(new FollowRequestApprovedEvent(REQUESTER_ID, TARGET_ID));
        }

        @Test
        void approveNextChunk_partialChunk_nobodyNewlyFollowed_noMore_noEvent() {
            when(followRequestRepository.findChunk(TARGET_ID, 100)).thenReturn(List.of(row(11L, REQUESTER_ID)));
            when(userPreferencesRepository.findProfileVisibilityForShare(TARGET_ID))
                    .thenReturn(Optional.of(ProfileVisibility.PUBLIC));
            when(followRequestRepository.claimChunk(any(), any())).thenReturn(List.of());

            assertThat(followRequestService.approveNextChunk(TARGET_ID, 100)).isFalse();
            verify(applicationEventPublisher, never()).publishEvent(any());
        }

        @Test
        void approveNextChunk_notPublic_claimsNothing_returnsStop() {
            when(followRequestRepository.findChunk(TARGET_ID, 2))
                    .thenReturn(List.of(row(11L, REQUESTER_ID), row(12L, OTHER_ID)));
            when(userPreferencesRepository.findProfileVisibilityForShare(TARGET_ID))
                    .thenReturn(Optional.of(ProfileVisibility.PRIVATE));

            assertThat(followRequestService.approveNextChunk(TARGET_ID, 2)).isFalse();
            InOrder order = inOrder(userPairLock, userPreferencesRepository);
            order.verify(userPairLock).lockAll(TARGET_ID, List.of(REQUESTER_ID, OTHER_ID));
            order.verify(userPreferencesRepository).findProfileVisibilityForShare(TARGET_ID);
            verify(followRequestRepository, never()).claimChunk(any(), any());
            verifyNoInteractions(followRepository, applicationEventPublisher);
        }

        @Test
        void approveNextChunk_nothingRead_noMore_noLock() {
            when(followRequestRepository.findChunk(TARGET_ID, 100)).thenReturn(List.of());

            assertThat(followRequestService.approveNextChunk(TARGET_ID, 100)).isFalse();
            verifyNoInteractions(userPairLock, userPreferencesRepository);
        }
    }
}
