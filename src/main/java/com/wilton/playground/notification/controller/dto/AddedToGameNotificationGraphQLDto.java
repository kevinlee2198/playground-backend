package com.wilton.playground.notification.controller.dto;

public class AddedToGameNotificationGraphQLDto extends NotificationGraphQLDto {
    private Long gameId;
    private Long actorId;

    public Long getGameId() {
        return gameId;
    }

    public void setGameId(Long gameId) {
        this.gameId = gameId;
    }

    public Long getActorId() {
        return actorId;
    }

    public void setActorId(Long actorId) {
        this.actorId = actorId;
    }
}
