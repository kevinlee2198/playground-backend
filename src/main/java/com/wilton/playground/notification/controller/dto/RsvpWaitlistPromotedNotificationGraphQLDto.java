package com.wilton.playground.notification.controller.dto;

import java.time.LocalDate;

public class RsvpWaitlistPromotedNotificationGraphQLDto extends NotificationGraphQLDto {
    private Long seriesId;
    private LocalDate occurrenceDate;
    /** Null unless the promotion happened after the occurrence was materialized into a game. */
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
