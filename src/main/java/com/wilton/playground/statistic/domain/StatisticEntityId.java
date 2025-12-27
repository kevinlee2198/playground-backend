package com.wilton.playground.statistic.domain;

import jakarta.persistence.Embeddable;
import java.io.Serializable;

@Embeddable
public class StatisticEntityId implements Serializable {
    private Long playerId;
    private Long gameId;

    public StatisticEntityId() {}

    public StatisticEntityId(long playerId, long gameId) {
        this.playerId = playerId;
        this.gameId = gameId;
    }

    public Long getPlayerId() {
        return playerId;
    }

    public void setPlayerId(Long playerId) {
        this.playerId = playerId;
    }

    public Long getGameId() {
        return gameId;
    }

    public void setGameId(Long gameId) {
        this.gameId = gameId;
    }
}
