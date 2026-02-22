package com.wilton.playground.notification.controller.dto;

public class FriendRequestReceivedNotificationGraphQLDto extends NotificationGraphQLDto {
    private String senderId;

    public String getSenderId() {
        return senderId;
    }

    public void setSenderId(String senderId) {
        this.senderId = senderId;
    }
}
