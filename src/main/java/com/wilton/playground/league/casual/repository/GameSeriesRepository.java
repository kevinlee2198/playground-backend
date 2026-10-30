package com.wilton.playground.league.casual.repository;

import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.domain.GameSeriesStatus;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface GameSeriesRepository extends JpaRepository<GameSeries, Long> {

    List<GameSeries> findByGroupIdAndStatus(Long groupId, GameSeriesStatus status);

    Optional<GameSeries> findByIdAndGroupId(Long id, Long groupId);

    /**
     * Locks a group's series in id order in one statement (PR 10 spec §3.6): departure cleanup
     * touches every ACTIVE series, and a fixed order means two departures in the same group
     * cannot deadlock. Nothing is managed beforehand, so no lock upgrade / version check.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<GameSeries> findByGroupIdAndStatusOrderByIdAsc(Long groupId, GameSeriesStatus status);

    Window<GameSeries> findByGroupId(Long groupId, ScrollPosition position, Limit limit, Sort sort);

    Window<GameSeries> findByGroupIdAndStatus(
            Long groupId, GameSeriesStatus status, ScrollPosition position, Limit limit, Sort sort);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select gs from GameSeries gs where gs.id = :id")
    Optional<GameSeries> findByIdForUpdate(@Param("id") Long id);

    /**
     * Scalar read for the pre-lock Cerbos check (PR 10 spec §3.5): loading the entity first would
     * make the following {@link #findByIdForUpdate} a lock upgrade on a managed instance, which
     * Hibernate version-checks — a concurrent write then fails instead of waiting.
     */
    @Query("select gs.groupId from GameSeries gs where gs.id = :id")
    Optional<Long> findGroupIdById(@Param("id") Long id);

    List<GameSeries> findByStatus(GameSeriesStatus status);
}
