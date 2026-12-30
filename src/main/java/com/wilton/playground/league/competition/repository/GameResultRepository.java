package com.wilton.playground.league.competition.repository;

import com.wilton.playground.core.domain.ComingGames;
import com.wilton.playground.league.competition.domain.GameResult;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface GameResultRepository extends JpaRepository<GameResult, Long> {

    String ARCHIVE_CANCELS = ComingGames.SQL;

    List<GameResult> findAllByIdIn(Collection<Long> gameIds);

    @Query("select r.id from GameResult r where r.id in :ids")
    Set<Long> findIdsByIdIn(@Param("ids") Collection<Long> ids);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<GameResult> findWithLockById(Long id);

    @Query(
            value = "select g.id as gameId, "
                    + "g.game_status as gameStatus, "
                    + "gs.id as sideId, "
                    + "gs.league_team_id as leagueTeamId, "
                    + "gr.forfeit_winner_side_id as forfeitWinnerSideId "
                    + "from game g "
                    + "join game_side gs on gs.game_id = g.id "
                    + "left join game_result gr on gr.id = g.id "
                    + "where g.season_id = :seasonId "
                    + "  and g.kind = 'REGULAR' "
                    + "  and ("
                    + "    g.game_status = 'FORFEITED' "
                    + "    or (gr.id is not null and gr.confirmed_at is not null)"
                    + "  )",
            nativeQuery = true)
    List<StandingsRawRow> findStandingsRawRows(@Param("seasonId") Long seasonId);

    @Query(value = "select g.id from game g where g.season_id = :seasonId order by g.id", nativeQuery = true)
    List<Long> findGameIdsOfSeason(@Param("seasonId") Long seasonId);

    @Query(
            value = "select g.id from game g join season s on s.id = g.season_id where s.league_id = :leagueId",
            nativeQuery = true)
    List<Long> findGameIdsOfLeague(@Param("leagueId") Long leagueId);

    @Query(
            value = "select distinct g.season_id from game g left join game_result r on r.id = g.id "
                    + "where g.season_id in (:seasonIds) "
                    + "  and (g.game_status not in ('SCHEDULED', 'CANCELLED') or r.id is not null "
                    + "    or exists (select 1 from game_side s "
                    + "      left join points_score p on p.side_id = s.id "
                    + "      left join sets_score ss on ss.side_id = s.id "
                    + "      left join tennis_score t on t.side_id = s.id "
                    + "      where s.game_id = g.id and coalesce(p.id, ss.id, t.id) is not null))",
            nativeQuery = true)
    Set<Long> findSeasonIdsWithAPlayedGame(@Param("seasonIds") Collection<Long> seasonIds);

    @Query(
            value = "select g.id from game g join season s on s.id = g.season_id "
                    + "where s.league_id = :leagueId and " + ARCHIVE_CANCELS + " order by g.id",
            nativeQuery = true)
    List<Long> findIdsToCancelAtArchive(@Param("leagueId") Long leagueId, @Param("now") Instant now);

    @Query(
            value = "select s.league_id as leagueId, "
                    + "count(*) filter (where " + ARCHIVE_CANCELS + ") as gamesToCancel, "
                    + "count(*) filter (where r.id is not null and r.confirmed_at is null "
                    + "  and g.game_status <> 'CANCELLED' "
                    + "  and not (" + ARCHIVE_CANCELS + ")) as unconfirmedResults, "
                    + "count(*) filter (where r.id is null and not (" + ComingGames.SQL + ") "
                    + "  and g.game_status in ('SCHEDULED', 'IN_PROGRESS', 'COMPLETE', 'FINALIZED')) "
                    + "  as unreportedPastGames "
                    + "from game g join season s on s.id = g.season_id "
                    + "left join game_result r on r.id = g.id "
                    + "where s.league_id in (:leagueIds) "
                    + "group by s.league_id",
            nativeQuery = true)
    List<ArchivePreviewCountsRow> countArchivePreview(
            @Param("leagueIds") Collection<Long> leagueIds, @Param("now") Instant now);
}
