package com.wilton.playground.league.competition.repository;

import com.wilton.playground.league.competition.domain.GameReminderSent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface GameReminderSentRepository extends JpaRepository<GameReminderSent, Long> {

    /**
     * Claims the right to send the game's pre-game reminder. Returns 1 when this call claimed it, 0
     * when it was already claimed. Run it in the transaction that publishes the notification so the
     * claim and the send commit together.
     */
    @Modifying
    @Query(
            value = "INSERT INTO game_reminder_sent (game_id) VALUES (:gameId) ON CONFLICT DO NOTHING",
            nativeQuery = true)
    int claim(@Param("gameId") Long gameId);
}
