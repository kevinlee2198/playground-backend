package com.wilton.playground.notification.controller.dto;

public class FollowRequestReceivedNotificationGraphQLDto extends NotificationGraphQLDto {
    private String requesterId;
    private Long requestId;

    public String getRequesterId() {
        return requesterId;
    }

    public void setRequesterId(String requesterId) {
        this.requesterId = requesterId;
    }

    public Long getRequestId() {
        return requestId;
    }

    public void setRequestId(Long requestId) {
        this.requestId = requestId;
    }
}
