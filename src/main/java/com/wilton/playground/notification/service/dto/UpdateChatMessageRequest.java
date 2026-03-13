package com.wilton.playground.notification.service.dto;

public abstract sealed class UpdateChatMessageRequest permits UpdateTextChatMessageRequest {
    private Long id;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }
}
