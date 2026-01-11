package com.wilton.playground.notification.controller.dto;

public class TextChatMessageGraphQLDto extends ChatMessageGraphQLDto {
    private String content;

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }
}
