package com.wilton.playground.notification.controller.dto.event;

public class ChatRoomMemberRemovedEventGraphQLDto extends AbstractChatEventGraphQLDto {
    private String userId;

    public String getUserId() {
        return userId;
    }

    public void setUserId(String userId) {
        this.userId = userId;
    }
}
