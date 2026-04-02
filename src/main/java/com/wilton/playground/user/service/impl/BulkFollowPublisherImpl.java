package com.wilton.playground.user.service.impl;

import com.wilton.playground.user.service.BulkFollowPublisher;
import com.wilton.playground.user.service.impl.dto.AcceptAllFollowRequestsEvent;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

@Service
public class BulkFollowPublisherImpl implements BulkFollowPublisher {
    private final ApplicationEventPublisher applicationEventPublisher;

    @Autowired
    public BulkFollowPublisherImpl(ApplicationEventPublisher applicationEventPublisher) {
        this.applicationEventPublisher = applicationEventPublisher;
    }

    @Override
    public void acceptAllFollowRequests(String userId) {
        applicationEventPublisher.publishEvent(new AcceptAllFollowRequestsEvent(userId));
    }
}
