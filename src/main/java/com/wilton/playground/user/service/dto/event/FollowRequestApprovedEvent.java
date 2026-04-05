package com.wilton.playground.user.service.dto.event;

/**
 * Event published when a single follow request is approved.
 * Triggers two notifications: one to the requester (approval) and one to the target (new follower).
 */
public record FollowRequestApprovedEvent(String requesterId, String approverId) {}
