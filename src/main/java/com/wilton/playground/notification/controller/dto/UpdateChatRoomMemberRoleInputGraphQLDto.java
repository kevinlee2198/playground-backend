package com.wilton.playground.notification.controller.dto;

import com.wilton.playground.common.notification.ChatRoomRole;

public record UpdateChatRoomMemberRoleInputGraphQLDto(Long chatRoomId, String userId, ChatRoomRole role) {}
