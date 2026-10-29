package com.wilton.playground.notification.controller.dto;

public class GameResultVoidedNotificationGraphQLDto extends NotificationGraphQLDto {
    private Long gameId;
    private Long voidedById;
    private String reason;

    public Long getGameId() {
        return gameId;
    }

    public void setGameId(Long gameId) {
        this.gameId = gameId;
    }

    public Long getVoidedById() {
        return voidedById;
    }

    public void setVoidedById(Long voidedById) {
        this.voidedById = voidedById;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }
}
