package com.wilton.playground.common.shared;

import com.wilton.playground.common.exception.InvalidGameStatusTransitionException;

public enum GameStatus {
    SCHEDULED {
        @Override
        public GameStatus next(GameLifecycleEvent event) {
            return switch (event) {
                case START -> IN_PROGRESS;
                case CONFIRM_RESULT -> FINALIZED;
                case CANCEL -> CANCELLED;
                case FORFEIT -> FORFEITED;
                default -> throw new InvalidGameStatusTransitionException(this);
            };
        }
    },
    IN_PROGRESS {
        @Override
        public GameStatus next(GameLifecycleEvent event) {
            return switch (event) {
                case FINISH -> COMPLETE;
                case CONFIRM_RESULT -> FINALIZED;
                case FORFEIT -> FORFEITED;
                default -> throw new InvalidGameStatusTransitionException(this);
            };
        }
    },
    COMPLETE {
        @Override
        public GameStatus next(GameLifecycleEvent event) {
            return switch (event) {
                case FINALIZE, CONFIRM_RESULT -> FINALIZED;
                case FORFEIT -> FORFEITED;
                default -> throw new InvalidGameStatusTransitionException(this);
            };
        }
    },
    FINALIZED {
        @Override
        public GameStatus next(GameLifecycleEvent event) {
            return switch (event) {
                case UNFINALIZE -> COMPLETE;
                default -> throw new InvalidGameStatusTransitionException(this);
            };
        }
    },
    FORFEITED {
        @Override
        public GameStatus next(GameLifecycleEvent event) {
            throw new InvalidGameStatusTransitionException(this);
        }
    },
    CANCELLED {
        @Override
        public GameStatus next(GameLifecycleEvent event) {
            return switch (event) {
                case RESUME -> SCHEDULED;
                default -> throw new InvalidGameStatusTransitionException(this);
            };
        }
    };

    public abstract GameStatus next(GameLifecycleEvent event);
}
