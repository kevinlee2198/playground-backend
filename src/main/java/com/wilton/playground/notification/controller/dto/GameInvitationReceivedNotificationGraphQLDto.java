package com.wilton.playground.notification.controller.dto;

public class GameInvitationReceivedNotificationGraphQLDto extends NotificationGraphQLDto {
    private Long gameId;
    private Long inviterId;

    public Long getGameId() {
        return gameId;
    }

    public void setGameId(Long gameId) {
        this.gameId = gameId;
    }

    public Long getInviterId() {
        return inviterId;
    }

    public void setInviterId(Long inviterId) {
        this.inviterId = inviterId;
    }
}
