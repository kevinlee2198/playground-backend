package com.wilton.playground.league.casual.repository;

import com.wilton.playground.league.casual.domain.OccurrenceRsvp;
import com.wilton.playground.league.casual.domain.RsvpSource;
import com.wilton.playground.league.casual.domain.RsvpStatus;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OccurrenceRsvpRepository extends JpaRepository<OccurrenceRsvp, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from OccurrenceRsvp r "
            + "where r.seriesId = :seriesId "
            + "  and r.localOccurrenceDate = :localOccurrenceDate "
            + "  and r.tombstonedAt is null")
    List<OccurrenceRsvp> findBySeriesIdAndLocalOccurrenceDateForUpdate(
            @Param("seriesId") Long seriesId, @Param("localOccurrenceDate") LocalDate localOccurrenceDate);

    Optional<OccurrenceRsvp> findBySeriesIdAndLocalOccurrenceDateAndUserId(
            Long seriesId, LocalDate localOccurrenceDate, Long userId);

    List<OccurrenceRsvp> findBySeriesIdAndLocalOccurrenceDate(Long seriesId, LocalDate localOccurrenceDate);

    List<OccurrenceRsvp> findBySeriesIdAndLocalOccurrenceDateAndStatusAndTombstonedAtIsNull(
            Long seriesId, LocalDate localOccurrenceDate, RsvpStatus status);

    /** Live rows for a batch of occurrences (cross product — callers filter to their exact pairs). */
    List<OccurrenceRsvp> findBySeriesIdInAndLocalOccurrenceDateInAndTombstonedAtIsNull(
            Collection<Long> seriesIds, Collection<LocalDate> localOccurrenceDates);

    /** One user's live rows for a batch of occurrences ({@code GameSeriesOccurrence.myRsvp}). */
    List<OccurrenceRsvp> findBySeriesIdInAndLocalOccurrenceDateInAndUserIdAndTombstonedAtIsNull(
            Collection<Long> seriesIds, Collection<LocalDate> localOccurrenceDates, Long userId);

    /** All rows of a series in a date window, tombstoned included (the standing sweep's preload). */
    List<OccurrenceRsvp> findBySeriesIdAndLocalOccurrenceDateIn(
            Long seriesId, Collection<LocalDate> localOccurrenceDates);

    /** A user's unresolved rows of one source in a series, tombstoned included (standing-change reconciliation). */
    List<OccurrenceRsvp> findBySeriesIdAndUserIdAndSourceAndResolvedToGameIdIsNull(
            Long seriesId, Long userId, RsvpSource source);

    /** A departing member's unresolved rows across series, tombstoned included. */
    List<OccurrenceRsvp> findBySeriesIdInAndUserIdAndResolvedToGameIdIsNull(Collection<Long> seriesIds, Long userId);

    /** A departing member's frozen rows across series. */
    List<OccurrenceRsvp> findBySeriesIdInAndUserIdAndResolvedToGameIdIsNotNull(Collection<Long> seriesIds, Long userId);

    /** Future, unresolved, live rows of one status in a series (which dates have a waitlist to drain). */
    List<OccurrenceRsvp>
            findBySeriesIdAndStatusAndResolvedToGameIdIsNullAndTombstonedAtIsNullAndLocalOccurrenceDateGreaterThanEqual(
                    Long seriesId, RsvpStatus status, LocalDate from);

    /**
     * Skip-date hook: tombstones every live row of the occurrence. No {@code clearAutomatically}: the
     * caller holds the locked, edited {@code GameSeries}, and no RSVP entity is loaded before this
     * runs (PR 10 spec §2.2, §4.5). Bulk updates leave {@code updatedAt} alone — it tracks when the
     * member's answer last changed, which orders {@code GameSeriesOccurrence.rsvps}.
     */
    @Modifying
    @Query("update OccurrenceRsvp r set r.tombstonedAt = :now "
            + "where r.seriesId = :seriesId and r.localOccurrenceDate = :localOccurrenceDate "
            + "  and r.tombstonedAt is null")
    int tombstone(
            @Param("seriesId") Long seriesId,
            @Param("localOccurrenceDate") LocalDate localOccurrenceDate,
            @Param("now") Instant now);

    /** Un-skip hook: restores every tombstoned row of the occurrence with its prior status. */
    @Modifying
    @Query("update OccurrenceRsvp r set r.tombstonedAt = null "
            + "where r.seriesId = :seriesId and r.localOccurrenceDate = :localOccurrenceDate "
            + "  and r.tombstonedAt is not null")
    int untombstone(@Param("seriesId") Long seriesId, @Param("localOccurrenceDate") LocalDate localOccurrenceDate);

    @Modifying
    @Query(
            value = "UPDATE occurrence_rsvp SET resolved_to_game_id = :gameId "
                    + "WHERE series_id = :seriesId AND local_occurrence_date = :localOccurrenceDate "
                    + "  AND resolved_to_game_id IS NULL "
                    + "  AND tombstoned_at IS NULL",
            nativeQuery = true)
    int markResolvedToGame(
            @Param("seriesId") Long seriesId,
            @Param("localOccurrenceDate") LocalDate localOccurrenceDate,
            @Param("gameId") Long gameId);
}
