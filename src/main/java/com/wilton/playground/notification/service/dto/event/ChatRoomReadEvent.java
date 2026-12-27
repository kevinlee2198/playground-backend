package com.wilton.playground.notification.service.dto.event;

public record ChatRoomReadEvent(Long chatRoomId, Long userId) implements ChatRoomEvent {}
