package com.wilton.playground.notification.controller.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public record SendMediaChatMessageInputGraphQLDto(
        @NotNull UUID requestId,
        @NotNull Long chatRoomId,
        @NotNull Long resourceId,
        @Size(max = 5000) String caption,
        Long replyToId) {}
