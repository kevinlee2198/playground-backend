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
            if (GameLifecycleEvent.FINALIZE == event) {
                return FINALIZED;
            } else {
                throw new InvalidGameStatusTransitionException(this);
            }
        }
    },
    FINALIZED {
        @Override
        public GameStatus next(GameLifecycleEvent event) {
            if (GameLifecycleEvent.UNFINALIZE == event) {
                return COMPLETE;
            } else {
                throw new InvalidGameStatusTransitionException(this);
            }
        }
    };

    public abstract GameStatus next(GameLifecycleEvent event);
}
