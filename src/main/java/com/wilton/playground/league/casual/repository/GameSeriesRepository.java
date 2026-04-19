package com.wilton.playground.league.casual.repository;

import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.domain.GameSeriesStatus;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface GameSeriesRepository extends JpaRepository<GameSeries, Long> {

    List<GameSeries> findByGroupIdAndStatus(Long groupId, GameSeriesStatus status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select gs from GameSeries gs where gs.id = :id")
    Optional<GameSeries> findByIdForUpdate(@Param("id") Long id);

    List<GameSeries> findByStatus(GameSeriesStatus status);
}
