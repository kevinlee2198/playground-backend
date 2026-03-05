package com.wilton.playground.notification.service.dto;

import com.wilton.playground.notification.domain.ChatRoomMember;

public record UpdateChatRoomMemberRoleResult(ChatRoomMember member, ChatRoomMember previousOwner) {}
