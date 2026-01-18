package com.wilton.playground.notification.controller.dto.event;

public abstract class AbstractChatMessageEventGraphQLDto extends AbstractChatEventGraphQLDto
        implements ChatMessageEventGraphQLDto {
    private Long chatMessageId;

    public Long getChatMessageId() {
        return chatMessageId;
    }

    public void setChatMessageId(Long chatMessageId) {
        this.chatMessageId = chatMessageId;
    }
}
