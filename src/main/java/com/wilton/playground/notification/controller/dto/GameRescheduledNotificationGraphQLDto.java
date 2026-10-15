package com.wilton.playground.notification.controller.dto;

import java.time.Instant;

public class GameRescheduledNotificationGraphQLDto extends NotificationGraphQLDto {
    private Long gameId;
    private Instant previousStartDate;

    public Long getGameId() {
        return gameId;
    }

    public void setGameId(Long gameId) {
        this.gameId = gameId;
    }

    public Instant getPreviousStartDate() {
        return previousStartDate;
    }

    public void setPreviousStartDate(Instant previousStartDate) {
        this.previousStartDate = previousStartDate;
    }
}
