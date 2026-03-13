package com.wilton.playground.notification.service.dto.event;

public final class ChatRoomMemberRemovedEvent extends AbstractChatEvent {
    private String userId;

    public String getUserId() {
        return userId;
    }

    public void setUserId(String userId) {
        this.userId = userId;
    }
}
