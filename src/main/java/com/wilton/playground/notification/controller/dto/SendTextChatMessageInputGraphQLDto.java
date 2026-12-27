package com.wilton.playground.notification.controller.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public record SendTextChatMessageInputGraphQLDto(
        @NotNull UUID requestId,
        Long chatRoomId,
        @Size(max = 5000) String content,
        Long replyToId) {}
