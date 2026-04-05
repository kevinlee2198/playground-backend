package com.wilton.playground.user.service.dto.event;

public record FollowRequestReceivedEvent(String recipientId, String requesterId, Long requestId) {}
