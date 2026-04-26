package com.wilton.playground.league.competition.repository;

import com.wilton.playground.league.competition.domain.GameResult;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface GameResultRepository extends JpaRepository<GameResult, Long> {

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
}
