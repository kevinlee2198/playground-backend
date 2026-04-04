package com.wilton.playground.common.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.exception.InvalidGameStatusTransitionException;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class GameStatusTest {

    @Nested
    class CompleteState {
        @Test
        void finalize_transitionsToFinalized() {
            GameStatus result = GameStatus.COMPLETE.next(GameLifecycleEvent.FINALIZE);
            assertThat(result).isEqualTo(GameStatus.FINALIZED);
        }

        @Test
        void start_throwsInvalidTransition() {
            assertThatThrownBy(() -> GameStatus.COMPLETE.next(GameLifecycleEvent.START))
                    .isInstanceOf(InvalidGameStatusTransitionException.class);
        }
    }

    @Nested
    class FinalizedState {
        @Test
        void unfinalize_transitionsToComplete() {
            GameStatus result = GameStatus.FINALIZED.next(GameLifecycleEvent.UNFINALIZE);
            assertThat(result).isEqualTo(GameStatus.COMPLETE);
        }

        @Test
        void start_throwsInvalidTransition() {
            assertThatThrownBy(() -> GameStatus.FINALIZED.next(GameLifecycleEvent.START))
                    .isInstanceOf(InvalidGameStatusTransitionException.class);
        }

        @Test
        void finish_throwsInvalidTransition() {
            assertThatThrownBy(() -> GameStatus.FINALIZED.next(GameLifecycleEvent.FINISH))
                    .isInstanceOf(InvalidGameStatusTransitionException.class);
        }

        @Test
        void finalize_throwsInvalidTransition() {
            assertThatThrownBy(() -> GameStatus.FINALIZED.next(GameLifecycleEvent.FINALIZE))
                    .isInstanceOf(InvalidGameStatusTransitionException.class);
        }
    }

    @Nested
    class ExistingTransitions {
        @Test
        void scheduled_start_transitionsToInProgress() {
            assertThat(GameStatus.SCHEDULED.next(GameLifecycleEvent.START)).isEqualTo(GameStatus.IN_PROGRESS);
        }

        @Test
        void inProgress_finish_transitionsToComplete() {
            assertThat(GameStatus.IN_PROGRESS.next(GameLifecycleEvent.FINISH)).isEqualTo(GameStatus.COMPLETE);
        }
    }
}
