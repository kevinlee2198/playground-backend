package com.wilton.playground.statistic.service.dto;

import org.springframework.util.Assert;

public class AbstractStatisticSaveRequest {
    protected final Long playerId;
    protected final Long gameId;

    public AbstractStatisticSaveRequest(Long playerId, Long gameId) {
        Assert.notNull(playerId, "playerId cannot be null");
        Assert.notNull(gameId, "gameId cannot be null");
        this.playerId = playerId;
        this.gameId = gameId;
    }

    public Long getPlayerId() {
        return playerId;
    }

    public Long getGameId() {
        return gameId;
    }
}
