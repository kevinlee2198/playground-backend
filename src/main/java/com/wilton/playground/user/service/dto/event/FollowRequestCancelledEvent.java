package com.wilton.playground.user.service.dto.event;

public record FollowRequestCancelledEvent(String targetId, String requesterId) {}
