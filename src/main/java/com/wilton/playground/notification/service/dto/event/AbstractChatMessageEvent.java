package com.wilton.playground.notification.service.dto.event;

public abstract sealed class AbstractChatMessageEvent extends AbstractChatEvent implements ChatMessageEvent
        permits ChatMessageSentEvent, ChatMessageUpdatedEvent, ChatMessageDeletedEvent {
    private Long chatMessageId;

    public Long getChatMessageId() {
        return chatMessageId;
    }

    public void setChatMessageId(Long chatMessageId) {
        this.chatMessageId = chatMessageId;
    }
}
