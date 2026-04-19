package com.wilton.playground.league.casual.repository;

import com.wilton.playground.league.casual.domain.OccurrenceRsvp;
import com.wilton.playground.league.casual.domain.RsvpStatus;
import jakarta.persistence.LockModeType;
import java.time.LocalDate;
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

    @Modifying
    @Query(
            value = "UPDATE occurrence_rsvp SET status = :newDefault, updated_at = NOW() "
                    + "WHERE series_id = :seriesId AND user_id = :userId "
                    + "  AND source = 'STANDING_DERIVED' "
                    + "  AND local_occurrence_date >= :startsFrom "
                    + "  AND resolved_to_game_id IS NULL "
                    + "  AND tombstoned_at IS NULL",
            nativeQuery = true)
    int updateStandingDerivedFuture(
            @Param("seriesId") Long seriesId,
            @Param("userId") Long userId,
            @Param("newDefault") String newDefault,
            @Param("startsFrom") LocalDate startsFrom);

    @Modifying
    @Query(
            value = "UPDATE occurrence_rsvp SET resolved_to_game_id = :gameId, updated_at = NOW() "
                    + "WHERE series_id = :seriesId AND local_occurrence_date = :localOccurrenceDate "
                    + "  AND resolved_to_game_id IS NULL "
                    + "  AND tombstoned_at IS NULL",
            nativeQuery = true)
    int markResolvedToGame(
            @Param("seriesId") Long seriesId,
            @Param("localOccurrenceDate") LocalDate localOccurrenceDate,
            @Param("gameId") Long gameId);

    default int updateStandingDerivedFuture(Long seriesId, Long userId, RsvpStatus newDefault, LocalDate startsFrom) {
        return updateStandingDerivedFuture(seriesId, userId, newDefault.name(), startsFrom);
    }
}
