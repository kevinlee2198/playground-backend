package com.wilton.playground.core.exception;

import com.wilton.playground.common.exception.RefusedException;

public class InsufficientGameRoleException extends RefusedException {

    private final Long gameId;

    public InsufficientGameRoleException(Long gameId) {
        super("Insufficient role on Game " + gameId);
        this.gameId = gameId;
    }

    public Long getGameId() {
        return gameId;
    }
}
