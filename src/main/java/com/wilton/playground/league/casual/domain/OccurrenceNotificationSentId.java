package com.wilton.playground.league.casual.domain;

import com.wilton.playground.notification.domain.NotificationTemplate;
import java.io.Serializable;
import java.time.LocalDate;
import java.util.Objects;

public class OccurrenceNotificationSentId implements Serializable {

    private Long seriesId;
    private LocalDate localOccurrenceDate;
    private NotificationTemplate template;

    public OccurrenceNotificationSentId() {}

    public OccurrenceNotificationSentId(Long seriesId, LocalDate localOccurrenceDate, NotificationTemplate template) {
        this.seriesId = seriesId;
        this.localOccurrenceDate = localOccurrenceDate;
        this.template = template;
    }

    public Long getSeriesId() {
        return seriesId;
    }

    public void setSeriesId(Long seriesId) {
        this.seriesId = seriesId;
    }

    public LocalDate getLocalOccurrenceDate() {
        return localOccurrenceDate;
    }

    public void setLocalOccurrenceDate(LocalDate localOccurrenceDate) {
        this.localOccurrenceDate = localOccurrenceDate;
    }

    public NotificationTemplate getTemplate() {
        return template;
    }

    public void setTemplate(NotificationTemplate template) {
        this.template = template;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof OccurrenceNotificationSentId that)) return false;
        return Objects.equals(seriesId, that.seriesId)
                && Objects.equals(localOccurrenceDate, that.localOccurrenceDate)
                && template == that.template;
    }

    @Override
    public int hashCode() {
        return Objects.hash(seriesId, localOccurrenceDate, template);
    }
}
