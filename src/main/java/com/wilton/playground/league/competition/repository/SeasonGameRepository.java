package com.wilton.playground.league.competition.repository;

import com.wilton.playground.core.domain.ComingGames;
import com.wilton.playground.core.domain.UnansweredScores;
import com.wilton.playground.league.competition.domain.Season;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

public interface SeasonGameRepository extends Repository<Season, Long> {

    String ARCHIVE_CANCELS = ComingGames.SQL;

    String DIVISION_OF_BOTH_TEAMS = "(select case when count(t.division_id) = count(*) "
            + "    and min(t.division_id) = max(t.division_id) then min(t.division_id) end "
            + "  from game_side s left join league_team t on t.id = s.league_team_id where s.game_id = g.id)";

    @Query(
            value = "select g.id as gameId, "
                    + "gs.id as sideId, "
                    + "gs.league_team_id as leagueTeamId, "
                    + "coalesce(gr.stated = 'FORFEIT', false) as forfeit, "
                    + "gr.stated_winner_side_id as statedWinnerSideId "
                    + "from game g "
                    + "join game_side gs on gs.game_id = g.id "
                    + "join game_result gr on gr.id = g.id "
                    + "where g.season_id = :seasonId "
                    + "  and g.kind = 'REGULAR' "
                    + "  and gr.confirmed_at is not null",
            nativeQuery = true)
    List<StandingsRawRow> findStandingsRawRows(@Param("seasonId") Long seasonId);

    @Query(value = "select g.id from game g where g.season_id = :seasonId order by g.id", nativeQuery = true)
    List<Long> findGameIdsOfSeason(@Param("seasonId") Long seasonId);

    @Query(
            value = "select g.id from game g join season s on s.id = g.season_id where s.league_id = :leagueId",
            nativeQuery = true)
    List<Long> findGameIdsOfLeague(@Param("leagueId") Long leagueId);

    @Query(value = "select distinct g.season_id from game g where g.id in (:gameIds)", nativeQuery = true)
    List<Long> findSeasonIdsOfGames(@Param("gameIds") Collection<Long> gameIds);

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
            value = "select distinct g.season_id as \"seasonId\", " + DIVISION_OF_BOTH_TEAMS + " as \"divisionId\" "
                    + "from game g where g.season_id in (:seasonIds) and " + ComingGames.SQL,
            nativeQuery = true)
    List<ComingGamesInSeasonRow> findWhereGamesAreComing(
            @Param("seasonIds") Collection<Long> seasonIds, @Param("now") Instant now);

    @Query(
            value = "select g.id from game g where g.season_id = :seasonId and g.start_date > :now "
                    + "and (cast(:divisionId as bigint) is null or " + DIVISION_OF_BOTH_TEAMS + " = :divisionId)",
            nativeQuery = true)
    List<Long> findIdsOfGamesAhead(
            @Param("seasonId") Long seasonId, @Param("divisionId") Long divisionId, @Param("now") Instant now);

    @Query(
            value = "select g.id from game g join season s on s.id = g.season_id "
                    + "where s.league_id = :leagueId and " + ARCHIVE_CANCELS + " order by g.id",
            nativeQuery = true)
    List<Long> findIdsToCancelAtArchive(@Param("leagueId") Long leagueId, @Param("now") Instant now);

    @Query(
            value = "select g.id from game_result r join game g on g.id = r.id "
                    + "join season s on s.id = g.season_id "
                    + "join community c on c.id = s.league_id and c.archived_at is null "
                    + "where " + UnansweredScores.SQL + " order by r.reported_at, r.id limit :limit",
            nativeQuery = true)
    List<Long> findIdsWithAnUnansweredScore(@Param("sentUntil") Instant sentUntil, @Param("limit") int limit);

    @Query(
            value = "select s.league_id as leagueId, "
                    + "count(*) filter (where " + ARCHIVE_CANCELS + ") as gamesToCancel, "
                    + "count(*) filter (where r.reported_at is not null and r.confirmed_at is null "
                    + "  and g.game_status <> 'CANCELLED' "
                    + "  and not (" + ARCHIVE_CANCELS + ")) as unconfirmedResults, "
                    + "count(*) filter (where r.reported_at is null and r.confirmed_at is null "
                    + "  and g.game_status <> 'CANCELLED' and not (" + ComingGames.SQL + ")) "
                    + "  as unreportedPastGames "
                    + "from game g join season s on s.id = g.season_id "
                    + "left join game_result r on r.id = g.id "
                    + "where s.league_id in (:leagueIds) "
                    + "group by s.league_id",
            nativeQuery = true)
    List<ArchivePreviewCountsRow> countArchivePreview(
            @Param("leagueIds") Collection<Long> leagueIds, @Param("now") Instant now);
}
