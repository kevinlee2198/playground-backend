package com.wilton.playground.user.service.dto.event;

public record FollowRequestApprovedEvent(Long requesterId, Long approverId) {}
