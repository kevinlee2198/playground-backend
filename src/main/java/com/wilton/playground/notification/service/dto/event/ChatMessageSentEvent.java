package com.wilton.playground.notification.service.dto.event;

public record ChatMessageSentEvent(Long chatRoomId, Long chatMessageId) implements ChatMessageEvent {}
