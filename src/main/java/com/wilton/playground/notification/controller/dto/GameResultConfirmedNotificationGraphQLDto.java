package com.wilton.playground.notification.controller.dto;

public class GameResultConfirmedNotificationGraphQLDto extends NotificationGraphQLDto {
    private Long gameId;
    private Long confirmerId;

    public Long getGameId() {
        return gameId;
    }

    public void setGameId(Long gameId) {
        this.gameId = gameId;
    }

    public Long getConfirmerId() {
        return confirmerId;
    }

    public void setConfirmerId(Long confirmerId) {
        this.confirmerId = confirmerId;
    }
}
