package com.wilton.playground.user.service;

import com.wilton.playground.user.repository.FollowRequestRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class PendingFollowRequestApprover {

    private static final Logger log = LoggerFactory.getLogger(PendingFollowRequestApprover.class);

    private static final int CHUNK_SIZE = 100;

    private final FollowRequestService followRequestService;
    private final FollowRequestRepository followRequestRepository;

    @Autowired
    public PendingFollowRequestApprover(
            FollowRequestService followRequestService, FollowRequestRepository followRequestRepository) {
        this.followRequestService = followRequestService;
        this.followRequestRepository = followRequestRepository;
    }

    public void approveAll(Long accountId) {
        while (followRequestService.approveNextChunk(accountId, CHUNK_SIZE)) {}
    }

    public void approveAllOnPublicAccounts() {
        for (Long accountId : followRequestRepository.findPublicTargetsWithPendingRequests()) {
            try {
                approveAll(accountId);
            } catch (RuntimeException e) {
                StackTraceElement[] trace = e.getStackTrace();
                log.warn(
                        "Approving the pending follow requests of a public account failed: {} at {}",
                        e.getClass().getName(),
                        trace.length == 0 ? "an unknown frame" : trace[0]);
            }
        }
    }
}
