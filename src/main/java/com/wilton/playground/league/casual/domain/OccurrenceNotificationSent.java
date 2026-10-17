package com.wilton.playground.league.casual.domain;

import com.wilton.playground.notification.domain.NotificationTemplate;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.time.LocalDate;

/**
 * Claim that a scheduled notification ({@code #12} / {@code #13}) was sent for one series occurrence.
 * Keyed by occurrence rather than game, so a send before materialization is not repeated after it.
 */
@Entity
@Table(name = "game_series_occurrence_notification_sent")
@IdClass(OccurrenceNotificationSentId.class)
public class OccurrenceNotificationSent {

    @Id
    @Column(name = "series_id")
    private Long seriesId;

    @Id
    @Column(name = "local_occurrence_date")
    private LocalDate localOccurrenceDate;

    @Id
    @Enumerated(EnumType.STRING)
    @Column(name = "template")
    private NotificationTemplate template;

    @NotNull
    @Column(name = "sent_at")
    private Instant sentAt = Instant.now();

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

    public Instant getSentAt() {
        return sentAt;
    }

    public void setSentAt(Instant sentAt) {
        this.sentAt = sentAt;
    }
}
