package com.wilton.playground.notification.controller.dto;

public class MemberRemovedNotificationGraphQLDto extends NotificationGraphQLDto {
    private Long communityId;
    private Long actorId;

    public Long getCommunityId() {
        return communityId;
    }

    public void setCommunityId(Long communityId) {
        this.communityId = communityId;
    }

    public Long getActorId() {
        return actorId;
    }

    public void setActorId(Long actorId) {
        this.actorId = actorId;
    }
}
