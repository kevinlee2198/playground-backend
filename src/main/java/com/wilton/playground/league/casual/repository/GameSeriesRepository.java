package com.wilton.playground.league.casual.repository;

import com.wilton.playground.league.casual.domain.GameSeries;
import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface GameSeriesRepository extends JpaRepository<GameSeries, Long> {

    List<GameSeries> findByGroupIdOrderByIdAsc(Long groupId);

    Optional<GameSeries> findByIdAndGroupId(Long id, Long groupId);

    Optional<GameSeries> findByGroupIdAndRequestId(Long groupId, UUID requestId);

    Window<GameSeries> findByGroupId(Long groupId, ScrollPosition position, Limit limit, Sort sort);

    @Query("select gs.id from GameSeries gs where gs.lastDay is null or gs.lastDay >= :day order by gs.id")
    List<Long> findIdsWithoutALastDayBefore(@Param("day") LocalDate day);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select gs from GameSeries gs where gs.id = :id")
    Optional<GameSeries> findByIdForUpdate(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<GameSeries> findWithLockByGroupIdAndTimeZoneIsNullOrderByIdAsc(Long groupId);

    /** For the check and the group's lock before {@link #findByIdForUpdate}, which has to be the first load. */
    @Query("select gs.groupId from GameSeries gs where gs.id = :id")
    Optional<Long> findGroupIdById(@Param("id") Long id);
}
