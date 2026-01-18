package com.wilton.playground.notification.service.dto.event;

public abstract class AbstractChatMessageEvent extends AbstractChatEvent implements ChatMessageEvent {
    private Long chatMessageId;

    public Long getChatMessageId() {
        return chatMessageId;
    }

    public void setChatMessageId(Long chatMessageId) {
        this.chatMessageId = chatMessageId;
    }
}
