package com.wilton.playground.notification.controller.dto.event;

public class ChatRoomMemberRemovedEventGraphQLDto extends AbstractChatEventGraphQLDto {
    private Long userId;

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }
}
