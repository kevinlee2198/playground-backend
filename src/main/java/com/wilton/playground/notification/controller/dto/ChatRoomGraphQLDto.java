package com.wilton.playground.notification.controller.dto;

import java.time.Instant;

public abstract class ChatRoomGraphQLDto {
    private Long id;
    private Instant createdDate;
    private Instant lastModifiedDate;
    private Instant lastMessageDate;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Instant getCreatedDate() {
        return createdDate;
    }

    public void setCreatedDate(Instant createdDate) {
        this.createdDate = createdDate;
    }

    public Instant getLastModifiedDate() {
        return lastModifiedDate;
    }

    public void setLastModifiedDate(Instant lastModifiedDate) {
        this.lastModifiedDate = lastModifiedDate;
    }

    public Instant getLastMessageDate() {
        return lastMessageDate;
    }

    public void setLastMessageDate(Instant lastMessageDate) {
        this.lastMessageDate = lastMessageDate;
    }
}
