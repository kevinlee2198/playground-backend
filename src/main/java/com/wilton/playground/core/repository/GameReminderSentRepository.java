package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.ComingGames;
import com.wilton.playground.core.domain.GameReminderSent;
import com.wilton.playground.core.domain.GameReminderSentId;
import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface GameReminderSentRepository extends JpaRepository<GameReminderSent, GameReminderSentId> {

    @Modifying
    @Query(
            value = "INSERT INTO game_reminder_sent (game_id, kind) VALUES (:gameId, :kind) ON CONFLICT DO NOTHING",
            nativeQuery = true)
    int claim(@Param("gameId") Long gameId, @Param("kind") String kind);

    @Modifying
    @Query("delete from GameReminderSent s where s.id.gameId = :gameId")
    void deleteByGameId(@Param("gameId") Long gameId);

    @Query("select g.id from Game g where " + ComingGames.JPQL
            + " and (g.startDate <= :latestStartToAsk and not exists (select 1 from GameReminderSent s"
            + " where s.id.gameId = g.id"
            + " and s.id.kind = com.wilton.playground.core.domain.GameReminderKind.QUESTION)"
            + " or g.startDate <= :latestStartToRemind and not exists (select 1 from GameReminderSent s"
            + " where s.id.gameId = g.id"
            + " and s.id.kind = com.wilton.playground.core.domain.GameReminderKind.DAY_BEFORE))"
            + " order by g.startDate, g.id")
    List<Long> findDueGameIds(
            @Param("now") Instant now,
            @Param("latestStartToAsk") Instant latestStartToAsk,
            @Param("latestStartToRemind") Instant latestStartToRemind);
}
