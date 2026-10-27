package com.wilton.playground.core.exception;

/** The caller may read the game but holds no role that permits the action. */
public class InsufficientGameRoleException extends RuntimeException {

    private final Long gameId;

    public InsufficientGameRoleException(Long gameId) {
        super("Insufficient role on Game " + gameId);
        this.gameId = gameId;
    }

    public Long getGameId() {
        return gameId;
    }
}
