package com.wilton.playground.statistic.service.dto;

import org.springframework.util.Assert;

public class AbstractStatisticSaveRequest {
    protected Long playerId;
    protected Long gameId;

    public AbstractStatisticSaveRequest(Long playerId, Long gameId) {
        Assert.notNull(playerId, "playerId cannot be null");
        this.playerId = playerId;
        this.gameId = gameId;
    }

    public Long getPlayerId() {
        return playerId;
    }

    public Long getGameId() {
        return gameId;
    }

    public void setGameId(Long gameId) {
        this.gameId = gameId;
    }
}
