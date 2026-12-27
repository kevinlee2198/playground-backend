package com.wilton.playground.notification.service.dto.event;

public sealed interface ChatMessageEvent extends ChatEvent
        permits ChatMessageSentEvent, ChatMessageUpdatedEvent, ChatMessageDeletedEvent {
    Long chatMessageId();
}
