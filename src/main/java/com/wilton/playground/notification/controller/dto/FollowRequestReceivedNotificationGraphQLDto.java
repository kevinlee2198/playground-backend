package com.wilton.playground.notification.controller.dto;

public class FollowRequestReceivedNotificationGraphQLDto extends NotificationGraphQLDto {
    private Long requesterId;
    private Long requestId;

    public Long getRequesterId() {
        return requesterId;
    }

    public void setRequesterId(Long requesterId) {
        this.requesterId = requesterId;
    }

    public Long getRequestId() {
        return requestId;
    }

    public void setRequestId(Long requestId) {
        this.requestId = requestId;
    }
}
