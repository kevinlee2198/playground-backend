package com.wilton.playground.notification.controller.dto;

public class RemoveChatRoomMemberResponseGraphQLDto {
    private Long chatRoomId;
    private String userId;

    public Long getChatRoomId() {
        return chatRoomId;
    }

    public void setChatRoomId(Long chatRoomId) {
        this.chatRoomId = chatRoomId;
    }

    public String getUserId() {
        return userId;
    }

    public void setUserId(String userId) {
        this.userId = userId;
    }
}
