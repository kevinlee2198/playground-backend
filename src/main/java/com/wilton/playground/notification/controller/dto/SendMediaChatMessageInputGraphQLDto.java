package com.wilton.playground.notification.controller.dto;

import jakarta.validation.constraints.NotNull;

public record SendMediaChatMessageInputGraphQLDto(
        @NotNull Long chatRoomId, @NotNull Long resourceId, String caption, Long replyToId) {}
