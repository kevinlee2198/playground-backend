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
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface GameRepository extends JpaRepository<Game, Long>, JpaSpecificationExecutor<Game> {
    /**
     * Loads the game holding a {@code FOR NO KEY UPDATE} row lock (Hibernate's PostgreSQL
     * {@code PESSIMISTIC_WRITE}) until the transaction ends. It excludes other writers of the row but not the
     * {@code FOR KEY SHARE} that child-row FK checks take, so inserts referencing the game are not blocked.
     *
     * <p>Transactions that write a {@code game} row, or decide on {@code game_status}, load it here first;
     * several games go through {@link #findWithLockByIdInOrderByIdAsc}. That includes {@code deleteGame},
     * which locks before its cascade deletes the child rows. Known exceptions (design N1 residual): the
     * individual-participant, statistic and {@code createTeamInstance(s)} writers read {@code game_status}
     * without this lock, and season, league and group deletes update {@code game} rows through their
     * {@code ON DELETE SET NULL} foreign keys without it; two league paths take the league lock but not this one:
     * {@code deleteSeason} (league → season → games, by the FK action) and {@code refreshTeamInstanceFromTeam}
     * (league → team_instance). A league archive locks league → games (id order) → seasons, the inverse of
     * {@code deleteSeason}'s season → games; that is safe because {@code deleteSeason} takes the league share lock
     * first. A group archive locks group → series (id order) → games (id order). Waits are bounded by
     * {@code lock_timeout} (10 s, Hikari {@code connection-init-sql}) and fail with
     * {@code PessimisticLockingFailureException}. Never add a {@code jakarta.persistence.lock.timeout} hint
     * of 0: that renders {@code NOWAIT}, so a contended lock fails at once instead of waiting.
     *
     * <p>Lock order: parent (league or group, share; league-side and core game writes) → game_series (group side) →
     * game → game_result → team_instance.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Game> findWithLockById(Long id);

    /**
     * Locks several games in ascending id order (Postgres takes row locks in ORDER BY order), so transactions
     * locking overlapping sets cannot deadlock. Pass a non-empty collection.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<Game> findWithLockByIdInOrderByIdAsc(Collection<Long> ids);

    /**
     * The game's league id, read without a lock and without loading the entity, so a caller can take the league
     * lock before {@link #findWithLockById}. Empty for a missing or non-league game. {@code league_id} is written
     * only at insert.
     */
    @Query("select g.leagueId from Game g where g.id = :id")
    Optional<Long> findLeagueIdById(@Param("id") Long id);

    /**
     * Unlocked, scalar: each game's league_id and group_id, read without loading the entity so a caller can lock its
     * league or group before the game. Both columns are written only at insert.
     */
    @Query("select g.id as id, g.leagueId as leagueId, g.groupId as groupId from Game g where g.id in :ids")
    List<GameParentRow> findParentsByIdIn(@Param("ids") Collection<Long> ids);

    /** Unlocked, scalar: what a permission check reads, without loading the entity (so a later findWithLockById is the first load). */
    @Query("select g.id as id, g.gameStatus as gameStatus, g.visibility as visibility, g.leagueId as leagueId,"
            + " g.groupId as groupId from Game g where g.id in :ids")
    List<GameAuthRow> findAuthRowsByIdIn(@Param("ids") Collection<Long> ids);

    /** Unlocked, scalar ids for a caller that locks the games next (an archive). */
    @Query("select g.id from Game g where g.groupId = :groupId and g.gameStatus = :status and g.startDate > :after"
            + " order by g.id")
    List<Long> findIdsByGroupIdAndGameStatusAndStartDateAfter(
            @Param("groupId") Long groupId, @Param("status") GameStatus status, @Param("after") Instant after);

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
