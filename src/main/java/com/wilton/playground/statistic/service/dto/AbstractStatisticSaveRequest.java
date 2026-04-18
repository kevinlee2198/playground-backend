package com.wilton.playground.statistic.service.dto;

import org.springframework.util.Assert;

public class AbstractStatisticSaveRequest {
    protected Long userId;
    protected Long gameId;

    public AbstractStatisticSaveRequest(Long userId, Long gameId) {
        Assert.notNull(userId, "userId cannot be null");
        this.userId = userId;
        this.gameId = gameId;
    }

    public Long getUserId() {
        return userId;
    }

    public Long getGameId() {
        return gameId;
    }

    public void setGameId(Long gameId) {
        this.gameId = gameId;
    }
}
