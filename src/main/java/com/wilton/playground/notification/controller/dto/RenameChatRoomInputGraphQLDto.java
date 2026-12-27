package com.wilton.playground.notification.controller.dto;

import jakarta.validation.constraints.Size;

public record RenameChatRoomInputGraphQLDto(
        Long chatRoomId, @Size(max = 100) String name) {}
