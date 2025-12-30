package com.wilton.playground.common.core;

public enum GameStatus {
    SCHEDULED {
        @Override
        public GameStatus next(GameEvent event) {
            if (GameEvent.START == event) {
                return IN_PROGRESS;
            } else {
                throw new IllegalStateException("Game is scheduled. Can only START.");
            }
        }
    },
    IN_PROGRESS {
        @Override
        public GameStatus next(GameEvent event) {
            if (GameEvent.FINISH == event) {
                return COMPLETE;
            } else {
                throw new IllegalStateException("Game is in progress. Can only COMPLETE.");
            }
        }
    },
    COMPLETE {
        @Override
        public GameStatus next(GameEvent event) {
            throw new IllegalStateException("Game is finished. No further changes allowed.");
        }
    };

    // Abstract method forces every state to define its transitions
    public abstract GameStatus next(GameEvent event);
}
