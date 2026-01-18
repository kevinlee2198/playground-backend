package com.wilton.playground.notification.service.dto.event;

import java.time.Instant;

public abstract class AbstractChatEvent implements ChatEvent {
    private Long chatRoomId;
    private Instant createdDate;

    public Long getChatRoomId() {
        return chatRoomId;
    }

    public void setChatRoomId(Long chatRoomId) {
        this.chatRoomId = chatRoomId;
    }

    public Instant getCreatedDate() {
        return createdDate;
    }

    public void setCreatedDate(Instant createdDate) {
        this.createdDate = createdDate;
    }
}
