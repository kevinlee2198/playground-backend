package com.wilton.playground.notification.controller.dto;

public class UpdateTextChatMessageResponseGraphQLDto {
    private TextChatMessageGraphQLDto message;

    public TextChatMessageGraphQLDto getMessage() {
        return message;
    }

    public void setMessage(TextChatMessageGraphQLDto message) {
        this.message = message;
    }
}
