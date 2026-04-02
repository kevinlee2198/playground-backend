package com.wilton.playground.user.service.impl;

import com.wilton.playground.user.service.FollowRequestService;
import com.wilton.playground.user.service.impl.dto.AcceptAllFollowRequestsEvent;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

@Component
public class BulkFollowEventListener {
    private final FollowRequestService followRequestService;

    @Autowired
    public BulkFollowEventListener(FollowRequestService followRequestService) {
        this.followRequestService = followRequestService;
    }

    @ApplicationModuleListener
    public void onAcceptAllFollowRequests(AcceptAllFollowRequestsEvent event) {
        followRequestService.bulkApprove(event.userId());
    }
}
