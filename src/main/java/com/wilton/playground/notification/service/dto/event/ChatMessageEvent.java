package com.wilton.playground.notification.service.dto.event;

public sealed interface ChatMessageEvent extends ChatRoomEvent permits ChatMessageSentEvent, ChatMessageUpdatedEvent {
    Long chatMessageId();
}
