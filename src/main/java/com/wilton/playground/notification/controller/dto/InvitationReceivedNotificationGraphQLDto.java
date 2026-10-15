package com.wilton.playground.notification.controller.dto;

public class InvitationReceivedNotificationGraphQLDto extends NotificationGraphQLDto {
    private Long invitationId;
    private Long inviterId;

    public Long getInvitationId() {
        return invitationId;
    }

    public void setInvitationId(Long invitationId) {
        this.invitationId = invitationId;
    }

    public Long getInviterId() {
        return inviterId;
    }

    public void setInviterId(Long inviterId) {
        this.inviterId = inviterId;
    }
}
