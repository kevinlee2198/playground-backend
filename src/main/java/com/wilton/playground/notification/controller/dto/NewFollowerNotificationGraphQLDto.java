package com.wilton.playground.notification.controller.dto;

public class NewFollowerNotificationGraphQLDto extends NotificationGraphQLDto {
    private String followerId;

    public String getFollowerId() {
        return followerId;
    }

    public void setFollowerId(String followerId) {
        this.followerId = followerId;
    }
}
