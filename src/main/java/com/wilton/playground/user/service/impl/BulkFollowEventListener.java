package com.wilton.playground.user.service.impl;

import com.wilton.playground.user.service.FollowRequestService;
import com.wilton.playground.user.service.FollowRequestService.ChunkCursor;
import com.wilton.playground.user.service.impl.dto.AcceptAllFollowRequestsEvent;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;

@Component
public class BulkFollowEventListener {
    private static final int CHUNK_SIZE = 100;

    private final FollowRequestService followRequestService;

    @Autowired
    public BulkFollowEventListener(FollowRequestService followRequestService) {
        this.followRequestService = followRequestService;
    }

    @ApplicationModuleListener(propagation = Propagation.NOT_SUPPORTED)
    public void onAcceptAllFollowRequests(AcceptAllFollowRequestsEvent event) {
        ChunkCursor cursor = followRequestService.approveNextChunk(event.userId(), null, CHUNK_SIZE);
        while (cursor != null) {
            cursor = followRequestService.approveNextChunk(event.userId(), cursor, CHUNK_SIZE);
        }
    }
}
