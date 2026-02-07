package com.wilton.playground.notification.controller.dto;

import java.util.Set;

public record CreateChatRoomInputGraphQLDto(String name, Set<String> userIds, boolean isDirectMessage) {}
