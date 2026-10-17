package com.wilton.playground.league.competition.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;

/** Claim that the pre-game reminder ({@code #13}) was sent for one league game. */
@Entity
@Table(name = "game_reminder_sent")
public class GameReminderSent {

    @Id
    @Column(name = "game_id")
    private Long gameId;

    @NotNull
    @Column(name = "sent_at")
    private Instant sentAt = Instant.now();

    public Long getGameId() {
        return gameId;
    }

    public void setGameId(Long gameId) {
        this.gameId = gameId;
    }

    public Instant getSentAt() {
        return sentAt;
    }

    public void setSentAt(Instant sentAt) {
        this.sentAt = sentAt;
    }
}
