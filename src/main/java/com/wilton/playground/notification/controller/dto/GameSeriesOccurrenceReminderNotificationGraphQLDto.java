package com.wilton.playground.notification.controller.dto;

import java.time.LocalDate;

public class GameSeriesOccurrenceReminderNotificationGraphQLDto extends NotificationGraphQLDto {
    private Long seriesId;
    private LocalDate occurrenceDate;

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
}
