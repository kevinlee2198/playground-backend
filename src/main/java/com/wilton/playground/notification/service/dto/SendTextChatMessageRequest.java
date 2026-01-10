package com.wilton.playground.notification.service.dto;

public class SendTextChatMessageRequest extends SendChatMessageRequest {
    private String message;

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }
}
