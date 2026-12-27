package com.wilton.playground.notification.controller.dto;

import jakarta.validation.Valid;

public record SendChatMessageInputGraphQLDto(
        @Valid SendTextChatMessageInputGraphQLDto textMessage,
        @Valid SendMediaChatMessageInputGraphQLDto mediaMessage) {}
