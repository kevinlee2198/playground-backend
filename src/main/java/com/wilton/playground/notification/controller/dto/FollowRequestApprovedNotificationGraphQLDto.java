package com.wilton.playground.notification.controller.dto;

public class FollowRequestApprovedNotificationGraphQLDto extends NotificationGraphQLDto {
    private String approverId;

    public String getApproverId() {
        return approverId;
    }

    public void setApproverId(String approverId) {
        this.approverId = approverId;
    }
}
