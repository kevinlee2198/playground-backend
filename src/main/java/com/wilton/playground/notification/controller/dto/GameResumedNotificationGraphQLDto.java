package com.wilton.playground.notification.controller.dto;

public class GameResumedNotificationGraphQLDto extends NotificationGraphQLDto {
    private Long gameId;

    public Long getGameId() {
        return gameId;
    }

    public void setGameId(Long gameId) {
        this.gameId = gameId;
    }
}
