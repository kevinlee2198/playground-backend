package com.wilton.playground.common.exception;

import com.wilton.playground.common.shared.GameStatus;

public class InvalidGameStatusTransitionException extends RuntimeException {
    private final GameStatus currentStatus;

    public InvalidGameStatusTransitionException(GameStatus currentStatus) {
        super("Invalid game status transition from " + currentStatus);
        this.currentStatus = currentStatus;
    }

    public GameStatus getCurrentStatus() {
        return currentStatus;
    }
}
