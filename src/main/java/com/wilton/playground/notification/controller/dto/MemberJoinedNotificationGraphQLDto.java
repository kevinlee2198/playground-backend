package com.wilton.playground.notification.controller.dto;

public class MemberJoinedNotificationGraphQLDto extends NotificationGraphQLDto {
    private Long communityId;
    private Long userId;

    public Long getCommunityId() {
        return communityId;
    }

    public void setCommunityId(Long communityId) {
        this.communityId = communityId;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }
}
