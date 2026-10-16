package com.wilton.playground.notification.controller.dto;

public class InviteLinkRedeemedNotificationGraphQLDto extends NotificationGraphQLDto {
    private Long inviteLinkId;
    private Long redeemerId;

    public Long getInviteLinkId() {
        return inviteLinkId;
    }

    public void setInviteLinkId(Long inviteLinkId) {
        this.inviteLinkId = inviteLinkId;
    }

    public Long getRedeemerId() {
        return redeemerId;
    }

    public void setRedeemerId(Long redeemerId) {
        this.redeemerId = redeemerId;
    }
}
