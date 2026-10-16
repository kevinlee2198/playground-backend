package com.wilton.playground.notification.controller.dto;

public class InvitationAcceptedNotificationGraphQLDto extends NotificationGraphQLDto {
    private Long invitationId;
    private Long accepterId;

    public Long getInvitationId() {
        return invitationId;
    }

    public void setInvitationId(Long invitationId) {
        this.invitationId = invitationId;
    }

    public Long getAccepterId() {
        return accepterId;
    }

    public void setAccepterId(Long accepterId) {
        this.accepterId = accepterId;
    }
}
