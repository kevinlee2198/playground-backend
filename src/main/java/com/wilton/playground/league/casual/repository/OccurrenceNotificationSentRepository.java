package com.wilton.playground.league.casual.repository;

import com.wilton.playground.league.casual.domain.OccurrenceNotificationSent;
import com.wilton.playground.league.casual.domain.OccurrenceNotificationSentId;
import java.time.LocalDate;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OccurrenceNotificationSentRepository
        extends JpaRepository<OccurrenceNotificationSent, OccurrenceNotificationSentId> {

    /**
     * Claims the right to send {@code template} for one occurrence. Returns 1 when this call claimed
     * it, 0 when it was already claimed. Run it in the transaction that publishes the notification so
     * the claim and the send commit together.
     *
     * @param template a {@code NotificationTemplate} name
     */
    @Modifying
    @Query(
            value = "INSERT INTO game_series_occurrence_notification_sent"
                    + " (series_id, local_occurrence_date, template)"
                    + " VALUES (:seriesId, :localOccurrenceDate, :template) ON CONFLICT DO NOTHING",
            nativeQuery = true)
    int claim(
            @Param("seriesId") Long seriesId,
            @Param("localOccurrenceDate") LocalDate localOccurrenceDate,
            @Param("template") String template);
}
