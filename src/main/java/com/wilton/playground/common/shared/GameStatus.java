package com.wilton.playground.common.shared;

import com.wilton.playground.common.exception.InvalidGameStatusTransitionException;

public enum GameStatus {
    SCHEDULED {
        @Override
        public GameStatus next(GameLifecycleEvent event) {
            return switch (event) {
                case START -> IN_PROGRESS;
                case CANCEL -> CANCELLED;
                default -> throw new InvalidGameStatusTransitionException(this);
            };
        }
    },
    IN_PROGRESS {
        @Override
        public GameStatus next(GameLifecycleEvent event) {
            return switch (event) {
                case FINISH -> COMPLETE;
                default -> throw new InvalidGameStatusTransitionException(this);
            };
        }
    },
    COMPLETE,
    FINALIZED,
    FORFEITED,
    CANCELLED {
        @Override
        public GameStatus next(GameLifecycleEvent event) {
            return switch (event) {
                case RESUME -> SCHEDULED;
                default -> throw new InvalidGameStatusTransitionException(this);
            };
        }
    };

    /** The step a person takes with the game itself. What becomes of its result is not a step here. */
    public GameStatus next(GameLifecycleEvent event) {
        throw new InvalidGameStatusTransitionException(this);
    }
}
