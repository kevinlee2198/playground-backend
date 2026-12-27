package com.wilton.playground.notification.service.dto.event;

public record ChatRoomMemberRemovedEvent(Long chatRoomId, Long userId) implements ChatRoomEvent {}
