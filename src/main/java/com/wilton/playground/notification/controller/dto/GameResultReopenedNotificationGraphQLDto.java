package com.wilton.playground.notification.controller.dto;

public class GameResultReopenedNotificationGraphQLDto extends NotificationGraphQLDto {
    private Long gameId;
    private Long reopenedById;
    private String reason;

    public Long getGameId() {
        return gameId;
    }

    public void setGameId(Long gameId) {
        this.gameId = gameId;
    }

    public Long getReopenedById() {
        return reopenedById;
    }

    public void setReopenedById(Long reopenedById) {
        this.reopenedById = reopenedById;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }
}
