package com.wilton.playground.notification.service.dto.event;

import com.wilton.playground.notification.domain.ChatRoomMember;

public record ChatRoomMemberAddedEvent(Long chatRoomId, ChatRoomMember member) implements ChatRoomEvent {}
