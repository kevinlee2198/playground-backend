package com.wilton.playground.notification.controller.dto;

public class FollowRequestApprovedNotificationGraphQLDto extends NotificationGraphQLDto {
    private Long approverId;

    public Long getApproverId() {
        return approverId;
    }

    public void setApproverId(Long approverId) {
        this.approverId = approverId;
    }
}
