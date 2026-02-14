package com.wilton.playground.notification.controller.dto;

import java.util.Set;

public record CreateGroupChatInputGraphQLDto(String name, Set<String> userIds) {}
