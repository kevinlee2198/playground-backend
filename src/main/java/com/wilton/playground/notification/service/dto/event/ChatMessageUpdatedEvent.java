package com.wilton.playground.notification.service.dto.event;

public record ChatMessageUpdatedEvent(Long chatRoomId, Long chatMessageId) implements ChatMessageEvent {}
