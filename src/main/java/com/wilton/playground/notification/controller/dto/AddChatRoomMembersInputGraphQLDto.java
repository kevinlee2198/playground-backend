package com.wilton.playground.notification.controller.dto;

import jakarta.validation.constraints.Size;
import java.util.Set;

public record AddChatRoomMembersInputGraphQLDto(
        Long chatRoomId, @Size(max = 100) Set<Long> userIds) {}
