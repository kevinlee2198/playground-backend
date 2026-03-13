package com.wilton.playground.notification.service.dto;

public final class UpdateTextChatMessageRequest extends UpdateChatMessageRequest {
    private String message;

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }
}
