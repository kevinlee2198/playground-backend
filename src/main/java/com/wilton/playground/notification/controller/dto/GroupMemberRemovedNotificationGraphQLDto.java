package com.wilton.playground.notification.controller.dto;

public class GroupMemberRemovedNotificationGraphQLDto extends NotificationGraphQLDto {
    private Long groupId;
    /** Null when the membership change had no human actor. */
    private Long actorId;

    public Long getGroupId() {
        return groupId;
    }

    public void setGroupId(Long groupId) {
        this.groupId = groupId;
    }

    public Long getActorId() {
        return actorId;
    }

    public void setActorId(Long actorId) {
        this.actorId = actorId;
    }
}
