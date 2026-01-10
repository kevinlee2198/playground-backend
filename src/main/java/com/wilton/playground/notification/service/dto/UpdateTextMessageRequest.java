package com.wilton.playground.notification.service.dto;

public class UpdateTextMessageRequest extends UpdateMessageRequest {
    private String message;

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }
}
