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
import java.util.Set;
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

    List<OccurrenceRsvp> findBySeriesIdInAndLocalOccurrenceDateInAndTombstonedAtIsNull(
            Collection<Long> seriesIds, Collection<LocalDate> localOccurrenceDates);

    List<OccurrenceRsvp> findBySeriesIdInAndLocalOccurrenceDateInAndUserIdAndTombstonedAtIsNull(
            Collection<Long> seriesIds, Collection<LocalDate> localOccurrenceDates, Long userId);

    List<OccurrenceRsvp> findBySeriesIdAndLocalOccurrenceDateIn(
            Long seriesId, Collection<LocalDate> localOccurrenceDates);

    List<OccurrenceRsvp> findBySeriesIdAndUserIdAndSourceAndResolvedToGameIdIsNull(
            Long seriesId, Long userId, RsvpSource source);

    List<OccurrenceRsvp> findBySeriesIdInAndUserIdAndResolvedToGameIdIsNull(Collection<Long> seriesIds, Long userId);

    List<OccurrenceRsvp> findBySeriesIdInAndUserIdAndResolvedToGameIdIsNotNull(Collection<Long> seriesIds, Long userId);

    /**
     * The scheduled games starting after {@code now} that the member said yes to or waits for, read without loading the
     * RSVPs, so that a caller can lock the games and their players before it loads them. Takes no lock: check the status
     * and the start again on the locked games.
     */
    @Query("select distinct g.id from OccurrenceRsvp r join Game g on g.id = r.resolvedToGameId "
            + "where r.seriesId in :seriesIds "
            + "  and r.userId = :userId "
            + "  and r.status in (YES, WAITLIST) "
            + "  and g.gameStatus = SCHEDULED "
            + "  and g.startDate > :now")
    Set<Long> findOpenGameIdsOfYesOrWaitlist(
            @Param("seriesIds") Collection<Long> seriesIds, @Param("userId") Long userId, @Param("now") Instant now);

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

    @Modifying
    @Query("update OccurrenceRsvp r set r.tombstonedAt = null "
            + "where r.seriesId = :seriesId and r.localOccurrenceDate = :localOccurrenceDate "
            + "  and r.tombstonedAt is not null")
    int untombstone(@Param("seriesId") Long seriesId, @Param("localOccurrenceDate") LocalDate localOccurrenceDate);

    /**
     * Deletes the live answers for the date of people who are no longer members of the group. Leaving a group keeps the
     * answers on games that are cancelled or have started, and those have no game any more once that game is deleted.
     * The caller holds the lock of the series, which leaving the group takes too.
     */
    @Modifying
    @Query("delete from OccurrenceRsvp r "
            + "where r.seriesId = :seriesId and r.localOccurrenceDate = :localOccurrenceDate "
            + "  and r.tombstonedAt is null "
            + "  and r.userId not in (select m.userId from GroupMembership m "
            + "    where m.groupId = :groupId and m.departedAt is null)")
    int deleteAnswersOfDepartedMembers(
            @Param("seriesId") Long seriesId,
            @Param("localOccurrenceDate") LocalDate localOccurrenceDate,
            @Param("groupId") Long groupId);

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
