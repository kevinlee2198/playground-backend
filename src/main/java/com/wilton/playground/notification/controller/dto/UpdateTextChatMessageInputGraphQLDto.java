package com.wilton.playground.notification.controller.dto;

import jakarta.validation.constraints.Size;

public record UpdateTextChatMessageInputGraphQLDto(
        Long id, @Size(max = 5000) String content) {}
