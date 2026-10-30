package com.wilton.playground.core.repository;

import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.Game;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;

public interface GameRepository extends JpaRepository<Game, Long>, JpaSpecificationExecutor<Game> {
    /**
     * Loads the game holding a {@code SELECT ... FOR UPDATE} row lock until the transaction ends. Every
     * transaction that writes a {@code game} row must load it through here as its first statement.
     * Converted so far: updateGame and cancelGame; startGame, endGame, finalize/unfinalize and league
     * reschedule/forfeit are converted in B4.
     *
     * <p>Lock order: game → game_result → team_instance.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Game> findWithLockById(Long id);

    /**
     * Locks several games in ascending id order (Postgres takes row locks in ORDER BY order), so transactions
     * locking overlapping sets cannot deadlock. Pass a non-empty collection.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<Game> findWithLockByIdInOrderByIdAsc(Collection<Long> ids);

    Window<Game> findByIdIn(Set<Long> ids, ScrollPosition position, Limit limit, Sort sort);

    Window<Game> findBySeasonId(Long seasonId, ScrollPosition position, Limit limit, Sort sort);

    Window<Game> findBySeasonIdAndGameStatus(
            Long seasonId, GameStatus gameStatus, ScrollPosition position, Limit limit, Sort sort);

    Window<Game> findByGroupId(Long groupId, ScrollPosition position, Limit limit, Sort sort);

    Window<Game> findByGroupIdAndGameStatus(
            Long groupId, GameStatus gameStatus, ScrollPosition position, Limit limit, Sort sort);

    /** The game materialized from one series occurrence, if any (unique per game_series_occurrence_uidx). */
    Optional<Game> findBySourceSeriesIdAndSourceOccurrenceDate(Long sourceSeriesId, LocalDate sourceOccurrenceDate);

    List<Game> findBySourceSeriesIdAndSourceOccurrenceDateIn(
            Long sourceSeriesId, Collection<LocalDate> sourceOccurrenceDates);

    /** Games materialized from a series, in one status, starting in {@code (after, atOrBefore]}. */
    List<Game> findBySourceSeriesIdIsNotNullAndGameStatusAndStartDateGreaterThanAndStartDateLessThanEqual(
            GameStatus gameStatus, Instant after, Instant atOrBefore);

    /** League games in one status starting in {@code (after, atOrBefore]}. */
    List<Game> findByLeagueIdIsNotNullAndGameStatusAndStartDateGreaterThanAndStartDateLessThanEqual(
            GameStatus gameStatus, Instant after, Instant atOrBefore);

    /** One league's games (every season and status) starting in {@code [from, to]}, for its calendar feed. */
    @EntityGraph(attributePaths = "location")
    List<Game> findWithLocationByLeagueIdAndStartDateBetweenOrderByStartDateAscIdAsc(
            Long leagueId, Instant from, Instant to);

    /** One group's games (every status) starting in {@code [from, to]}, for its calendar feed. */
    @EntityGraph(attributePaths = "location")
    List<Game> findWithLocationByGroupIdAndStartDateBetweenOrderByStartDateAscIdAsc(
            Long groupId, Instant from, Instant to);
}
