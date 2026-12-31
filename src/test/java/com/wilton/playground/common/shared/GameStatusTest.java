package com.wilton.playground.common.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.exception.InvalidGameStatusTransitionException;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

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

    @Nested
    class Resume {
        @Test
        void cancelled_isScheduledAgain() {
            assertThat(GameStatus.CANCELLED.next(GameLifecycleEvent.RESUME)).isEqualTo(GameStatus.SCHEDULED);
        }

        @ParameterizedTest
        @EnumSource(value = GameStatus.class, names = "CANCELLED", mode = EnumSource.Mode.EXCLUDE)
        void anyOther_isRejected(GameStatus from) {
            assertThatThrownBy(() -> from.next(GameLifecycleEvent.RESUME))
                    .isInstanceOf(InvalidGameStatusTransitionException.class);
        }
    }

    @Nested
    class ConfirmResult {
        @ParameterizedTest
        @EnumSource(
                value = GameStatus.class,
                names = {"SCHEDULED", "IN_PROGRESS", "COMPLETE"})
        void confirmResult_finalizes(GameStatus from) {
            assertThat(from.next(GameLifecycleEvent.CONFIRM_RESULT)).isEqualTo(GameStatus.FINALIZED);
        }

        @ParameterizedTest
        @EnumSource(
                value = GameStatus.class,
                names = {"FINALIZED", "FORFEITED", "CANCELLED"})
        void confirmResult_rejected(GameStatus from) {
            assertThatThrownBy(() -> from.next(GameLifecycleEvent.CONFIRM_RESULT))
                    .isInstanceOf(InvalidGameStatusTransitionException.class);
        }
    }

    @ParameterizedTest
    @EnumSource(
            value = GameStatus.class,
            names = {"SCHEDULED", "IN_PROGRESS"})
    void finalize_stillCompleteOnly(GameStatus from) {
        assertThatThrownBy(() -> from.next(GameLifecycleEvent.FINALIZE))
                .isInstanceOf(InvalidGameStatusTransitionException.class);
    }
}
