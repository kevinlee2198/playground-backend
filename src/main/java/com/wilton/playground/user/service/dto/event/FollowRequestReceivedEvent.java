package com.wilton.playground.user.service.dto.event;

public record FollowRequestReceivedEvent(Long recipientId, Long requesterId, Long requestId) {}
