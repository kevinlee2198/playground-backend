package com.wilton.playground.league.exception;

import com.wilton.playground.common.exception.RefusedException;

public class SelfConfirmBlockedException extends RefusedException {

    private final Long gameId;
    private final Long userId;

    public SelfConfirmBlockedException(Long gameId, Long userId) {
        super("User " + userId + " cannot confirm their own reported result for Game " + gameId);
        this.gameId = gameId;
        this.userId = userId;
    }

    public Long getGameId() {
        return gameId;
    }

    public Long getUserId() {
        return userId;
    }
}
