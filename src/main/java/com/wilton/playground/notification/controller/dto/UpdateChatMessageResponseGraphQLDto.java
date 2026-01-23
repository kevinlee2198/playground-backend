package com.wilton.playground.notification.controller.dto;

public class UpdateChatMessageResponseGraphQLDto {
    private ChatMessageGraphQLDto chatMessage;

    public ChatMessageGraphQLDto getChatMessage() {
        return chatMessage;
    }

    public void setChatMessage(ChatMessageGraphQLDto chatMessage) {
        this.chatMessage = chatMessage;
    }
}
