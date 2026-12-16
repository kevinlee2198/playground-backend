package com.wilton.playground.user.service.impl;

import com.wilton.playground.user.service.PendingFollowRequestApprover;
import com.wilton.playground.user.service.impl.dto.AcceptAllFollowRequestsEvent;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;

@Component
public class BulkFollowEventListener {

    private final PendingFollowRequestApprover pendingFollowRequestApprover;

    @Autowired
    public BulkFollowEventListener(PendingFollowRequestApprover pendingFollowRequestApprover) {
        this.pendingFollowRequestApprover = pendingFollowRequestApprover;
    }

    @ApplicationModuleListener(propagation = Propagation.NOT_SUPPORTED)
    public void onAcceptAllFollowRequests(AcceptAllFollowRequestsEvent event) {
        pendingFollowRequestApprover.approveAll(event.userId());
    }
}
