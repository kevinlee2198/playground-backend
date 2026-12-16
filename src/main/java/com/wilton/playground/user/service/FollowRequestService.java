package com.wilton.playground.user.service;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.user.domain.Follow;
import com.wilton.playground.user.domain.FollowRequest;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.domain.ProfileVisibility;
import com.wilton.playground.user.repository.FollowRepository;
import com.wilton.playground.user.repository.FollowRequestRepository;
import com.wilton.playground.user.repository.PendingFollowRequestRow;
import com.wilton.playground.user.repository.UserPreferencesRepository;
import com.wilton.playground.user.service.dto.event.BulkFollowRequestApprovedEvent;
import com.wilton.playground.user.service.dto.event.FollowRequestApprovedEvent;
import com.wilton.playground.user.service.dto.event.FollowRequestCancelledEvent;
import com.wilton.playground.user.service.dto.event.FollowRequestReceivedEvent;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FollowRequestService {

    public record ChunkCursor(Instant createdDate, Long id) {}

    private static final Logger log = LoggerFactory.getLogger(FollowRequestService.class);

    private final FollowRequestRepository followRequestRepository;
    private final FollowRepository followRepository;
    private final UserPreferencesRepository userPreferencesRepository;
    private final UserPairLock userPairLock;
    private final ApplicationEventPublisher applicationEventPublisher;

    @Autowired
    public FollowRequestService(
            FollowRequestRepository followRequestRepository,
            FollowRepository followRepository,
            UserPreferencesRepository userPreferencesRepository,
            UserPairLock userPairLock,
            ApplicationEventPublisher applicationEventPublisher) {
        this.followRequestRepository = followRequestRepository;
        this.followRepository = followRepository;
        this.userPreferencesRepository = userPreferencesRepository;
        this.userPairLock = userPairLock;
        this.applicationEventPublisher = applicationEventPublisher;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public FollowRequest create(PlaygroundUser requesterUser, PlaygroundUser targetUser) {
        FollowRequest request = new FollowRequest();
        request.setRequester(requesterUser);
        request.setTarget(targetUser);
        FollowRequest saved = followRequestRepository.save(request);
        applicationEventPublisher.publishEvent(
                new FollowRequestReceivedEvent(targetUser.getId(), requesterUser.getId(), saved.getId()));
        log.debug("Follow request sent");
        return saved;
    }

    @Transactional
    public Follow approve(Long requestId, PlaygroundPrincipal principal) {
        Long requesterId = findOwned(requestId, FollowRequest::getTarget, principal)
                .getRequester()
                .getId();
        userPairLock.lock(requesterId, principal.id());
        if (followRequestRepository.deleteForTarget(requestId, principal.id()) == 0) {
            throw notFound(requestId);
        }
        if (followRepository.insertIgnoreDuplicate(requesterId, principal.id()) > 0) {
            applicationEventPublisher.publishEvent(new FollowRequestApprovedEvent(requesterId, principal.id()));
        }
        log.debug("Follow request approved");
        return followRepository
                .findByFollower_IdAndFollowing_Id(requesterId, principal.id())
                .orElseThrow();
    }

    @Transactional
    public void decline(Long requestId, PlaygroundPrincipal principal) {
        Long requesterId = findOwned(requestId, FollowRequest::getTarget, principal)
                .getRequester()
                .getId();
        userPairLock.lock(requesterId, principal.id());
        if (followRequestRepository.deleteForTarget(requestId, principal.id()) == 0) {
            throw notFound(requestId);
        }
        log.debug("Follow request declined");
    }

    @Transactional
    public void cancel(Long requestId, PlaygroundPrincipal principal) {
        Long targetId = findOwned(requestId, FollowRequest::getRequester, principal)
                .getTarget()
                .getId();
        userPairLock.lock(principal.id(), targetId);
        if (followRequestRepository.deleteForRequester(requestId, principal.id()) == 0) {
            throw notFound(requestId);
        }
        applicationEventPublisher.publishEvent(new FollowRequestCancelledEvent(targetId, principal.id()));
        log.debug("Follow request cancelled");
    }

    @Transactional
    public ChunkCursor approveNextChunk(Long targetUserId, ChunkCursor after, int size) {
        List<PendingFollowRequestRow> chunk = after == null
                ? followRequestRepository.findChunk(targetUserId, size)
                : followRequestRepository.findChunkAfter(targetUserId, after.createdDate(), after.id(), size);
        if (chunk.isEmpty()) {
            return null;
        }
        userPairLock.lockAll(
                targetUserId,
                chunk.stream().map(PendingFollowRequestRow::getRequesterId).toList());
        if (userPreferencesRepository
                .findProfileVisibilityForShare(targetUserId)
                .filter(ProfileVisibility.PUBLIC::equals)
                .isEmpty()) {
            log.debug("Bulk follow approval stopped: the account is no longer public");
            return null;
        }
        List<Long> claimed = followRequestRepository.claimChunk(
                targetUserId, chunk.stream().map(PendingFollowRequestRow::getId).toArray(Long[]::new));
        List<FollowRequestApprovedEvent> approvals = new ArrayList<>();
        for (Long requesterId : claimed) {
            if (followRepository.insertIgnoreDuplicate(requesterId, targetUserId) > 0) {
                approvals.add(new FollowRequestApprovedEvent(requesterId, targetUserId));
            }
        }
        if (!approvals.isEmpty()) {
            applicationEventPublisher.publishEvent(new BulkFollowRequestApprovedEvent(approvals));
        }
        log.debug("Bulk follow approval chunk done");
        PendingFollowRequestRow last = chunk.getLast();
        return new ChunkCursor(last.getCreatedDate(), last.getId());
    }

    private FollowRequest findOwned(
            Long requestId, Function<FollowRequest, PlaygroundUser> owner, PlaygroundPrincipal principal) {
        FollowRequest request = followRequestRepository.findById(requestId).orElseThrow(() -> notFound(requestId));
        if (!owner.apply(request).getId().equals(principal.id())) {
            throw notFound(requestId);
        }
        return request;
    }

    private static ResourceNotFoundException notFound(Long requestId) {
        return new ResourceNotFoundException("FollowRequest", "id", requestId);
    }
}
