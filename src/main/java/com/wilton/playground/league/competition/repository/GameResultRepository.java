package com.wilton.playground.league.competition.repository;

import com.wilton.playground.league.competition.domain.GameResult;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface GameResultRepository extends JpaRepository<GameResult, Long> {

    /** A league game not started by the clock. */
    String UPCOMING = "g.game_status = 'SCHEDULED' and g.start_date > :now";

    /**
     * The games an archive cancels: every upcoming game, reported or not (PD-1). The one PD-1 switch point: to keep
     * upcoming games with a reported result, append
     * {@code " and not exists (select 1 from game_result pending where pending.id = g.id)"}. The archive's id query
     * and every preview bucket are written against it, so they cannot drift and stay disjoint.
     */
    String ARCHIVE_CANCELS = UPCOMING;

    List<GameResult> findAllByIdIn(Collection<Long> gameIds);

    /**
     * Pessimistic-write lock on a single game's result row. Used by
     * {@code GameResultService.dispute} to serialise against concurrent {@code confirm} on the
     * same row.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<GameResult> findWithLockById(Long id);

    @Query(
            value = "select g.id as gameId, "
                    + "g.game_status as gameStatus, "
                    + "ti.id as teamInstanceId, "
                    + "ti.source_team_id as sourceTeamId, "
                    + "gr.forfeit_winner_team_instance_id as forfeitWinnerTeamInstanceId "
                    + "from game g "
                    + "join team_instance ti on ti.game_id = g.id "
                    + "left join game_result gr on gr.id = g.id "
                    + "where g.season_id = :seasonId "
                    + "  and ("
                    + "    g.game_status = 'FORFEITED' "
                    + "    or (gr.id is not null and gr.confirmed_at is not null)"
                    + "  )",
            nativeQuery = true)
    List<StandingsRawRow> findStandingsRawRows(@Param("seasonId") Long seasonId);

    /** Unlocked, scalar: the caller locks the games afterwards, by id. */
    @Query(
            value = "select g.id from game g where g.league_id = :leagueId and " + ARCHIVE_CANCELS + " order by g.id",
            nativeQuery = true)
    List<Long> findIdsToCancelAtArchive(@Param("leagueId") Long leagueId, @Param("now") Instant now);

    /**
     * Per league: the games an archive would cancel, the unconfirmed results on games it would neither cancel nor
     * find already cancelled, and the past games with no result. No game is counted twice. A league with no games
     * has no row. Callers never pass an empty collection.
     */
    @Query(
            value = "select g.league_id as leagueId, "
                    + "count(*) filter (where " + ARCHIVE_CANCELS + ") as gamesToCancel, "
                    + "count(*) filter (where r.id is not null and r.confirmed_at is null "
                    + "  and g.game_status <> 'CANCELLED' "
                    + "  and not (" + ARCHIVE_CANCELS + ")) as unconfirmedResults, "
                    + "count(*) filter (where r.id is null and g.start_date <= :now "
                    + "  and g.game_status in ('SCHEDULED', 'IN_PROGRESS', 'COMPLETE', 'FINALIZED')) "
                    + "  as unreportedPastGames "
                    + "from game g left join game_result r on r.id = g.id "
                    + "where g.league_id in (:leagueIds) "
                    + "group by g.league_id",
            nativeQuery = true)
    List<ArchivePreviewCountsRow> countArchivePreview(
            @Param("leagueIds") Collection<Long> leagueIds, @Param("now") Instant now);
}
