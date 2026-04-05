package com.wilton.playground.user.service.dto.event;

import java.util.List;

/**
 * Event published when follow requests are bulk-approved.
 * Each item represents one successfully inserted follow (requester approved by target).
 */
public record BulkFollowRequestApprovedEvent(List<FollowRequestApprovedEvent> approvals) {}
