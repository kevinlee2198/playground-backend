package com.wilton.playground.notification.controller.dto;

import jakarta.validation.constraints.Size;
import java.util.UUID;

public record SendTextChatMessageInputGraphQLDto(
        UUID requestId, Long chatRoomId, @Size(max = 5000) String content, Long replyToId) {}
