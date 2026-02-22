package com.wilton.playground.notification.controller.dto;

public class FriendRequestAcceptedNotificationGraphQLDto extends NotificationGraphQLDto {
    private String accepterId;

    public String getAccepterId() {
        return accepterId;
    }

    public void setAccepterId(String accepterId) {
        this.accepterId = accepterId;
    }
}
