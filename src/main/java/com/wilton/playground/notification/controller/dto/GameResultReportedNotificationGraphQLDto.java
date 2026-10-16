package com.wilton.playground.notification.controller.dto;

public class GameResultReportedNotificationGraphQLDto extends NotificationGraphQLDto {
    private Long gameId;
    private Long reporterId;

    public Long getGameId() {
        return gameId;
    }

    public void setGameId(Long gameId) {
        this.gameId = gameId;
    }

    public Long getReporterId() {
        return reporterId;
    }

    public void setReporterId(Long reporterId) {
        this.reporterId = reporterId;
    }
}
