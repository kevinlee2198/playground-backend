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

    Window<GameSeries> findByGroupId(Long groupId, ScrollPosition position, Limit limit, Sort sort);

    Window<GameSeries> findByGroupIdAndStatus(
            Long groupId, GameSeriesStatus status, ScrollPosition position, Limit limit, Sort sort);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select gs from GameSeries gs where gs.id = :id")
    Optional<GameSeries> findByIdForUpdate(@Param("id") Long id);

    List<GameSeries> findByStatus(GameSeriesStatus status);
}
