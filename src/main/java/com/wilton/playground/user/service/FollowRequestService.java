package com.wilton.playground.user.service;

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
import com.wilton.playground.user.service.dto.event.BulkFollowRequestApprovedEvent;
import com.wilton.playground.user.service.dto.event.FollowRequestApprovedEvent;
import com.wilton.playground.user.service.dto.event.FollowRequestCancelledEvent;
import com.wilton.playground.user.service.dto.event.FollowRequestReceivedEvent;
import com.wilton.playground.user.service.dto.event.NewFollowerEvent;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FollowRequestService {

    public sealed interface CreateFollowRequestResult {
        record RequestCreated(FollowRequest followRequest) implements CreateFollowRequestResult {}

        record InstantFollowCreated(Follow follow) implements CreateFollowRequestResult {}
    }

    private static final Logger log = LoggerFactory.getLogger(FollowRequestService.class);

    private final FollowRequestRepository followRequestRepository;
    private final FollowRepository followRepository;
    private final UserPreferencesService userPreferencesService;
    private final UserBlockRepository userBlockRepository;
    private final ApplicationEventPublisher applicationEventPublisher;

    @Autowired
    public FollowRequestService(
            FollowRequestRepository followRequestRepository,
            FollowRepository followRepository,
            UserPreferencesService userPreferencesService,
            UserBlockRepository userBlockRepository,
            ApplicationEventPublisher applicationEventPublisher) {
        this.followRequestRepository = followRequestRepository;
        this.followRepository = followRepository;
        this.userPreferencesService = userPreferencesService;
        this.userBlockRepository = userBlockRepository;
        this.applicationEventPublisher = applicationEventPublisher;
    }

    @Transactional
    public CreateFollowRequestResult create(PlaygroundUser requesterUser, PlaygroundUser targetUser) {
        // TOCTOU: re-read profileVisibility inside this transaction
        UserPreferences prefs = userPreferencesService.getByUserId(targetUser.getId());
        if (prefs.getProfileVisibility() == ProfileVisibility.PUBLIC) {
            // Target switched to PUBLIC — create instant follow
            Follow follow = new Follow();
            follow.setFollower(requesterUser);
            follow.setFollowing(targetUser);
            Follow saved = followRepository.save(follow);
            applicationEventPublisher.publishEvent(new NewFollowerEvent(targetUser.getId(), requesterUser.getId()));
            log.debug(
                    "TOCTOU: target {} switched to PUBLIC, created instant follow for {}",
                    targetUser.getId(),
                    requesterUser.getId());
            return new CreateFollowRequestResult.InstantFollowCreated(saved);
        }

        // Still PRIVATE — create follow request
        FollowRequest request = new FollowRequest();
        request.setRequester(requesterUser);
        request.setTarget(targetUser);
        FollowRequest saved = followRequestRepository.save(request);
        applicationEventPublisher.publishEvent(
                new FollowRequestReceivedEvent(targetUser.getId(), requesterUser.getId(), saved.getId()));
        log.debug("User {} sent follow request to {}", requesterUser.getId(), targetUser.getId());
        return new CreateFollowRequestResult.RequestCreated(saved);
    }

    @Transactional
    public Follow approve(Long requestId, PlaygroundPrincipal principal) {
        FollowRequest request = followRequestRepository
                .findById(requestId)
                .orElseThrow(() -> new ResourceNotFoundException("FollowRequest", "id", requestId));
        // Oracle prevention: same error for "not found" and "not target"
        if (!request.getTarget().getId().equals(principal.id())) {
            throw new ResourceNotFoundException("FollowRequest", "id", requestId);
        }
        // Insert follow before deleting request — if concurrent bulk-approve already inserted
        // the follow, the unique index prevents duplicates and this whole transaction rolls back
        // cleanly rather than losing the request without creating the follow.
        Follow follow = new Follow();
        follow.setFollower(request.getRequester());
        follow.setFollowing(request.getTarget());
        Follow saved = followRepository.save(follow);
        followRequestRepository.delete(request);
        // TOCTOU block re-check
        boolean blocked = userBlockRepository.existsByBlocker_IdAndBlocked_IdOrBlocker_IdAndBlocked_Id(
                request.getRequester().getId(),
                principal.id(),
                principal.id(),
                request.getRequester().getId());
        if (blocked) {
            followRepository.delete(saved);
            throw new AccessDeniedException("Cannot approve: one of the users has blocked the other");
        }
        applicationEventPublisher.publishEvent(
                new FollowRequestApprovedEvent(request.getRequester().getId(), principal.id()));
        log.debug(
                "User {} approved follow request {} from {}",
                principal.id(),
                requestId,
                request.getRequester().getId());
        return saved;
    }

    @Transactional
    public void decline(Long requestId, PlaygroundPrincipal principal) {
        FollowRequest request = followRequestRepository
                .findById(requestId)
                .orElseThrow(() -> new ResourceNotFoundException("FollowRequest", "id", requestId));
        if (!request.getTarget().getId().equals(principal.id())) {
            throw new ResourceNotFoundException("FollowRequest", "id", requestId);
        }
        followRequestRepository.delete(request);
        log.debug("User {} declined follow request {}", principal.id(), requestId);
    }

    @Transactional
    public void cancel(Long requestId, PlaygroundPrincipal principal) {
        FollowRequest request = followRequestRepository
                .findById(requestId)
                .orElseThrow(() -> new ResourceNotFoundException("FollowRequest", "id", requestId));
        if (!request.getRequester().getId().equals(principal.id())) {
            throw new ResourceNotFoundException("FollowRequest", "id", requestId);
        }
        followRequestRepository.delete(request);
        applicationEventPublisher.publishEvent(
                new FollowRequestCancelledEvent(request.getTarget().getId(), principal.id()));
        log.debug("User {} cancelled follow request {}", principal.id(), requestId);
    }

    @Transactional
    public void bulkApprove(Long targetUserId) {
        List<FollowRequest> requests = followRequestRepository.findByTarget_Id(targetUserId);
        if (requests.isEmpty()) {
            return;
        }
        List<FollowRequestApprovedEvent> approvals = new ArrayList<>();
        for (FollowRequest request : requests) {
            int inserted = followRepository.insertIgnoreDuplicate(
                    request.getRequester().getId(), targetUserId);
            if (inserted > 0) {
                approvals.add(
                        new FollowRequestApprovedEvent(request.getRequester().getId(), targetUserId));
            }
        }
        followRequestRepository.deleteAll(requests);
        if (!approvals.isEmpty()) {
            applicationEventPublisher.publishEvent(new BulkFollowRequestApprovedEvent(approvals));
        }
        log.debug("Bulk-approved {} follow requests for user {}", requests.size(), targetUserId);
    }
}
