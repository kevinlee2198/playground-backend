package com.wilton.playground.notification.controller.dto;

import jakarta.validation.constraints.Size;
import java.util.Set;
import java.util.UUID;

public record CreateGroupChatInputGraphQLDto(
        UUID requestId,
        @Size(max = 100) String name,
        @Size(max = 100) Set<Long> userIds) {}
