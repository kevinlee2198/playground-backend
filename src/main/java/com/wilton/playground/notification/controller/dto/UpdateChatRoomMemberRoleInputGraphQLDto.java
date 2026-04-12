package com.wilton.playground.notification.controller.dto;

import com.wilton.playground.common.shared.ChatRoomRole;

public record UpdateChatRoomMemberRoleInputGraphQLDto(Long chatRoomId, Long userId, ChatRoomRole role) {}
