package com.wilton.playground.notification.controller.dto;

public class NewFollowerNotificationGraphQLDto extends NotificationGraphQLDto {
    private Long followerId;

    public Long getFollowerId() {
        return followerId;
    }

    public void setFollowerId(Long followerId) {
        this.followerId = followerId;
    }
}
