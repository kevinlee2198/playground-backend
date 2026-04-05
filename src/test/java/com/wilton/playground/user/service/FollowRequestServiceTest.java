package com.wilton.playground.user.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.user.domain.Follow;
import com.wilton.playground.user.domain.FollowRequest;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.domain.ProfileVisibility;
import com.wilton.playground.user.domain.UserPreferences;
import com.wilton.playground.user.repository.FollowRepository;
import com.wilton.playground.user.repository.FollowRequestRepository;
import com.wilton.playground.user.repository.UserBlockRepository;
import com.wilton.playground.user.service.FollowRequestService.CreateFollowRequestResult;
import com.wilton.playground.user.service.dto.event.BulkFollowRequestApprovedEvent;
import com.wilton.playground.user.service.dto.event.FollowRequestApprovedEvent;
import com.wilton.playground.user.service.dto.event.FollowRequestCancelledEvent;
import com.wilton.playground.user.service.dto.event.FollowRequestReceivedEvent;
import com.wilton.playground.user.service.dto.event.NewFollowerEvent;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

class FollowRequestServiceTest {

    private static final String REQUESTER_ID = "requester-user-1";
    private static final String TARGET_ID = "target-user-2";
    private static final String OTHER_ID = "other-user-3";

    private FollowRequestService followRequestService;

    @Mock
    private FollowRequestRepository followRequestRepository;

    @Mock
    private FollowRepository followRepository;

    @Mock
    private UserPreferencesService userPreferencesService;

    @Mock
    private UserBlockRepository userBlockRepository;

    @Mock
    private ApplicationEventPublisher applicationEventPublisher;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        followRequestService = new FollowRequestService(
                followRequestRepository,
                followRepository,
                userPreferencesService,
                userBlockRepository,
                applicationEventPublisher);
    }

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

    private FollowRequest createFollowRequest(Long id, PlaygroundUser requester, PlaygroundUser target) {
        FollowRequest request = new FollowRequest();
        request.setId(id);
        request.setRequester(requester);
        request.setTarget(target);
        return request;
    }

    private Follow createFollow(PlaygroundUser follower, PlaygroundUser following) {
        Follow follow = new Follow();
        follow.setFollower(follower);
        follow.setFollowing(following);
        return follow;
    }

    private UserPreferences createPrefs(ProfileVisibility visibility) {
        UserPreferences prefs = new UserPreferences();
        prefs.setProfileVisibility(visibility);
        return prefs;
    }

    @Nested
    class Create {

        @Test
        void privateTarget_createsRequestAndPublishesNotification() {
            PlaygroundUser requester = createUser(REQUESTER_ID);
            PlaygroundUser target = createUser(TARGET_ID);
            UserPreferences prefs = createPrefs(ProfileVisibility.PRIVATE);
            FollowRequest savedRequest = createFollowRequest(42L, requester, target);

            when(userPreferencesService.getByUserId(TARGET_ID)).thenReturn(prefs);
            when(followRequestRepository.save(any(FollowRequest.class))).thenReturn(savedRequest);

            CreateFollowRequestResult result = followRequestService.create(requester, target);

            assertThat(result).isInstanceOf(CreateFollowRequestResult.RequestCreated.class);
            CreateFollowRequestResult.RequestCreated created = (CreateFollowRequestResult.RequestCreated) result;
            assertThat(created.followRequest()).isSameAs(savedRequest);

            verify(followRequestRepository).save(any(FollowRequest.class));
            verify(followRepository, never()).save(any(Follow.class));

            ArgumentCaptor<FollowRequestReceivedEvent> notifCaptor =
                    ArgumentCaptor.forClass(FollowRequestReceivedEvent.class);
            verify(applicationEventPublisher).publishEvent(notifCaptor.capture());
            FollowRequestReceivedEvent event = notifCaptor.getValue();
            assertThat(event.recipientId()).isEqualTo(TARGET_ID);
            assertThat(event.requesterId()).isEqualTo(REQUESTER_ID);
            assertThat(event.requestId()).isNotNull();
        }

        @Test
        void toctouVisibilityChange_createsInstantFollow() {
            PlaygroundUser requester = createUser(REQUESTER_ID);
            PlaygroundUser target = createUser(TARGET_ID);
            UserPreferences prefs = createPrefs(ProfileVisibility.PUBLIC);
            Follow savedFollow = createFollow(requester, target);

            when(userPreferencesService.getByUserId(TARGET_ID)).thenReturn(prefs);
            when(followRepository.save(any(Follow.class))).thenReturn(savedFollow);

            CreateFollowRequestResult result = followRequestService.create(requester, target);

            assertThat(result).isInstanceOf(CreateFollowRequestResult.InstantFollowCreated.class);
            CreateFollowRequestResult.InstantFollowCreated created =
                    (CreateFollowRequestResult.InstantFollowCreated) result;
            assertThat(created.follow()).isSameAs(savedFollow);

            verify(followRepository).save(any(Follow.class));
            verify(followRequestRepository, never()).save(any(FollowRequest.class));

            ArgumentCaptor<NewFollowerEvent> notifCaptor = ArgumentCaptor.forClass(NewFollowerEvent.class);
            verify(applicationEventPublisher).publishEvent(notifCaptor.capture());
            NewFollowerEvent event = notifCaptor.getValue();
            assertThat(event.recipientId()).isEqualTo(TARGET_ID);
            assertThat(event.followerId()).isEqualTo(REQUESTER_ID);
        }
    }

    @Nested
    class Approve {

        @Test
        void validApproval_deletesRequestCreatesFollowPublishesNotifications() {
            PlaygroundUser requester = createUser(REQUESTER_ID);
            PlaygroundUser target = createUser(TARGET_ID);
            FollowRequest request = createFollowRequest(10L, requester, target);
            Follow savedFollow = createFollow(requester, target);
            PlaygroundPrincipal principal = createPrincipal(TARGET_ID);

            when(followRequestRepository.findById(10L)).thenReturn(Optional.of(request));
            when(followRepository.save(any(Follow.class))).thenReturn(savedFollow);
            when(userBlockRepository.existsByBlockerIdAndBlockedIdOrBlockerIdAndBlockedId(
                            REQUESTER_ID, TARGET_ID, TARGET_ID, REQUESTER_ID))
                    .thenReturn(false);

            Follow result = followRequestService.approve(10L, principal);

            assertThat(result).isSameAs(savedFollow);
            verify(followRequestRepository).delete(request);
            verify(followRepository).save(any(Follow.class));

            ArgumentCaptor<FollowRequestApprovedEvent> notifCaptor =
                    ArgumentCaptor.forClass(FollowRequestApprovedEvent.class);
            verify(applicationEventPublisher).publishEvent(notifCaptor.capture());
            FollowRequestApprovedEvent event = notifCaptor.getValue();
            assertThat(event.requesterId()).isEqualTo(REQUESTER_ID);
            assertThat(event.approverId()).isEqualTo(TARGET_ID);
        }

        @Test
        void notFound_throwsResourceNotFound() {
            PlaygroundPrincipal principal = createPrincipal(TARGET_ID);
            when(followRequestRepository.findById(99L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> followRequestService.approve(99L, principal))
                    .isInstanceOf(ResourceNotFoundException.class);
        }

        @Test
        void notTarget_throwsResourceNotFound() {
            PlaygroundUser requester = createUser(REQUESTER_ID);
            PlaygroundUser target = createUser(TARGET_ID);
            FollowRequest request = createFollowRequest(10L, requester, target);
            PlaygroundPrincipal principal = createPrincipal(OTHER_ID);

            when(followRequestRepository.findById(10L)).thenReturn(Optional.of(request));

            assertThatThrownBy(() -> followRequestService.approve(10L, principal))
                    .isInstanceOf(ResourceNotFoundException.class);
        }

        @Test
        void toctouBlockCheck_deletesFollowAndThrows() {
            PlaygroundUser requester = createUser(REQUESTER_ID);
            PlaygroundUser target = createUser(TARGET_ID);
            FollowRequest request = createFollowRequest(10L, requester, target);
            Follow savedFollow = createFollow(requester, target);
            PlaygroundPrincipal principal = createPrincipal(TARGET_ID);

            when(followRequestRepository.findById(10L)).thenReturn(Optional.of(request));
            when(followRepository.save(any(Follow.class))).thenReturn(savedFollow);
            when(userBlockRepository.existsByBlockerIdAndBlockedIdOrBlockerIdAndBlockedId(
                            REQUESTER_ID, TARGET_ID, TARGET_ID, REQUESTER_ID))
                    .thenReturn(true);

            assertThatThrownBy(() -> followRequestService.approve(10L, principal))
                    .isInstanceOf(AccessDeniedException.class);

            verify(followRepository).delete(savedFollow);
            verify(applicationEventPublisher, never()).publishEvent(any(FollowRequestApprovedEvent.class));
        }
    }

    @Nested
    class Decline {

        @Test
        void validDecline_deletesRequest() {
            PlaygroundUser requester = createUser(REQUESTER_ID);
            PlaygroundUser target = createUser(TARGET_ID);
            FollowRequest request = createFollowRequest(10L, requester, target);
            PlaygroundPrincipal principal = createPrincipal(TARGET_ID);

            when(followRequestRepository.findById(10L)).thenReturn(Optional.of(request));

            followRequestService.decline(10L, principal);

            verify(followRequestRepository).delete(request);
        }

        @Test
        void notFound_throwsResourceNotFound() {
            PlaygroundPrincipal principal = createPrincipal(TARGET_ID);
            when(followRequestRepository.findById(99L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> followRequestService.decline(99L, principal))
                    .isInstanceOf(ResourceNotFoundException.class);
        }

        @Test
        void notTarget_throwsResourceNotFound() {
            PlaygroundUser requester = createUser(REQUESTER_ID);
            PlaygroundUser target = createUser(TARGET_ID);
            FollowRequest request = createFollowRequest(10L, requester, target);
            PlaygroundPrincipal principal = createPrincipal(OTHER_ID);

            when(followRequestRepository.findById(10L)).thenReturn(Optional.of(request));

            assertThatThrownBy(() -> followRequestService.decline(10L, principal))
                    .isInstanceOf(ResourceNotFoundException.class);
        }
    }

    @Nested
    class Cancel {

        @Test
        void validCancel_deletesRequestAndCleansUpNotifications() {
            PlaygroundUser requester = createUser(REQUESTER_ID);
            PlaygroundUser target = createUser(TARGET_ID);
            FollowRequest request = createFollowRequest(10L, requester, target);
            PlaygroundPrincipal principal = createPrincipal(REQUESTER_ID);

            when(followRequestRepository.findById(10L)).thenReturn(Optional.of(request));

            followRequestService.cancel(10L, principal);

            verify(followRequestRepository).delete(request);
            ArgumentCaptor<FollowRequestCancelledEvent> cancelledCaptor =
                    ArgumentCaptor.forClass(FollowRequestCancelledEvent.class);
            verify(applicationEventPublisher).publishEvent(cancelledCaptor.capture());
            FollowRequestCancelledEvent cancelledEvent = cancelledCaptor.getValue();
            assertThat(cancelledEvent.targetId()).isEqualTo(TARGET_ID);
            assertThat(cancelledEvent.requesterId()).isEqualTo(REQUESTER_ID);
        }

        @Test
        void notFound_throwsResourceNotFound() {
            PlaygroundPrincipal principal = createPrincipal(REQUESTER_ID);
            when(followRequestRepository.findById(99L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> followRequestService.cancel(99L, principal))
                    .isInstanceOf(ResourceNotFoundException.class);
        }

        @Test
        void notRequester_throwsResourceNotFound() {
            PlaygroundUser requester = createUser(REQUESTER_ID);
            PlaygroundUser target = createUser(TARGET_ID);
            FollowRequest request = createFollowRequest(10L, requester, target);
            PlaygroundPrincipal principal = createPrincipal(OTHER_ID);

            when(followRequestRepository.findById(10L)).thenReturn(Optional.of(request));

            assertThatThrownBy(() -> followRequestService.cancel(10L, principal))
                    .isInstanceOf(ResourceNotFoundException.class);
        }
    }

    @Nested
    class BulkApprove {

        @Test
        void noPendingRequests_doesNothing() {
            when(followRequestRepository.findByTargetId(TARGET_ID)).thenReturn(List.of());

            followRequestService.bulkApprove(TARGET_ID);

            verify(followRepository, never()).insertIgnoreDuplicate(any(), any());
            verify(followRequestRepository, never()).deleteAll(any());
            verify(applicationEventPublisher, never()).publishEvent(any(BulkFollowRequestApprovedEvent.class));
        }

        @Test
        void pendingRequests_approvesAllAndPublishesNotifications() {
            PlaygroundUser requester1 = createUser(REQUESTER_ID);
            PlaygroundUser requester2 = createUser(OTHER_ID);
            PlaygroundUser target = createUser(TARGET_ID);
            FollowRequest request1 = createFollowRequest(1L, requester1, target);
            FollowRequest request2 = createFollowRequest(2L, requester2, target);
            List<FollowRequest> requests = List.of(request1, request2);

            when(followRequestRepository.findByTargetId(TARGET_ID)).thenReturn(requests);
            when(followRepository.insertIgnoreDuplicate(REQUESTER_ID, TARGET_ID))
                    .thenReturn(1);
            when(followRepository.insertIgnoreDuplicate(OTHER_ID, TARGET_ID)).thenReturn(1);

            followRequestService.bulkApprove(TARGET_ID);

            verify(followRepository).insertIgnoreDuplicate(REQUESTER_ID, TARGET_ID);
            verify(followRepository).insertIgnoreDuplicate(OTHER_ID, TARGET_ID);
            verify(followRequestRepository).deleteAll(requests);

            ArgumentCaptor<BulkFollowRequestApprovedEvent> notifCaptor =
                    ArgumentCaptor.forClass(BulkFollowRequestApprovedEvent.class);
            verify(applicationEventPublisher).publishEvent(notifCaptor.capture());
            BulkFollowRequestApprovedEvent event = notifCaptor.getValue();
            assertThat(event.approvals()).hasSize(2);
        }

        @Test
        void concurrentApprove_skipsAlreadyInsertedFollow() {
            PlaygroundUser requester = createUser(REQUESTER_ID);
            PlaygroundUser target = createUser(TARGET_ID);
            FollowRequest request = createFollowRequest(1L, requester, target);
            List<FollowRequest> requests = List.of(request);

            when(followRequestRepository.findByTargetId(TARGET_ID)).thenReturn(requests);
            when(followRepository.insertIgnoreDuplicate(REQUESTER_ID, TARGET_ID))
                    .thenReturn(0);

            followRequestService.bulkApprove(TARGET_ID);

            verify(followRepository).insertIgnoreDuplicate(REQUESTER_ID, TARGET_ID);
            verify(followRequestRepository).deleteAll(requests);
            verify(applicationEventPublisher, never()).publishEvent(any(BulkFollowRequestApprovedEvent.class));
        }
    }
}
