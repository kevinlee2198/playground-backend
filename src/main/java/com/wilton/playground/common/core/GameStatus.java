package com.wilton.playground.common.core;

import com.wilton.playground.common.exception.InvalidGameStatusTransitionException;

public enum GameStatus {
    SCHEDULED {
        @Override
        public GameStatus next(GameLifecycleEvent event) {
            if (GameLifecycleEvent.START == event) {
                return IN_PROGRESS;
            } else {
                throw new InvalidGameStatusTransitionException(this);
            }
        }
    },
    IN_PROGRESS {
        @Override
        public GameStatus next(GameLifecycleEvent event) {
            if (GameLifecycleEvent.FINISH == event) {
                return COMPLETE;
            } else {
                throw new InvalidGameStatusTransitionException(this);
            }
        }
    },
    COMPLETE {
        @Override
        public GameStatus next(GameLifecycleEvent event) {
            throw new InvalidGameStatusTransitionException(this);
        }
    };

    // Abstract method forces every state to define its transitions
    public abstract GameStatus next(GameLifecycleEvent event);
}
