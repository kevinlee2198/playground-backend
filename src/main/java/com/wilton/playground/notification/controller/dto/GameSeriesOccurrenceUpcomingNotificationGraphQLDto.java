package com.wilton.playground.notification.controller.dto;

import java.time.LocalDate;

public class GameSeriesOccurrenceUpcomingNotificationGraphQLDto extends NotificationGraphQLDto {
    private Long seriesId;
    private LocalDate occurrenceDate;
    /** Null unless the occurrence was already materialized into a game when this was sent. */
    private Long gameId;

    public Long getSeriesId() {
        return seriesId;
    }

    public void setSeriesId(Long seriesId) {
        this.seriesId = seriesId;
    }

    public LocalDate getOccurrenceDate() {
        return occurrenceDate;
    }

    public void setOccurrenceDate(LocalDate occurrenceDate) {
        this.occurrenceDate = occurrenceDate;
    }

    public Long getGameId() {
        return gameId;
    }

    public void setGameId(Long gameId) {
        this.gameId = gameId;
    }
}
