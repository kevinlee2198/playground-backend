package com.wilton.playground.notification.service.dto.event;

public final class ChatRoomMemberRemovedEvent extends AbstractChatEvent {
    private Long userId;

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }
}
