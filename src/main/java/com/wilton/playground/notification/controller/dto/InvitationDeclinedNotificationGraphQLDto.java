package com.wilton.playground.notification.controller.dto;

public class InvitationDeclinedNotificationGraphQLDto extends NotificationGraphQLDto {
    private Long invitationId;
    private Long declinerId;

    public Long getInvitationId() {
        return invitationId;
    }

    public void setInvitationId(Long invitationId) {
        this.invitationId = invitationId;
    }

    public Long getDeclinerId() {
        return declinerId;
    }

    public void setDeclinerId(Long declinerId) {
        this.declinerId = declinerId;
    }
}
