package com.wilton.playground.user.service.dto.event;

public record FollowRequestCancelledEvent(Long targetId, Long requesterId) {}
