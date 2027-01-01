package com.wilton.playground.common.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.exception.InvalidGameStatusTransitionException;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

class GameStatusTest {

    @ParameterizedTest
    @CsvSource({"SCHEDULED, START, IN_PROGRESS", "IN_PROGRESS, FINISH, COMPLETE", "CANCELLED, RESUME, SCHEDULED"})
    void aStepLeadsOn(GameStatus from, GameLifecycleEvent event, GameStatus to) {
        assertThat(from.next(event)).isEqualTo(to);
    }

    @ParameterizedTest
    @CsvSource({"COMPLETE, START", "FINALIZED, START", "FINALIZED, FINISH"})
    void aGameThatIsOver_isNotStartedOrEnded(GameStatus from, GameLifecycleEvent event) {
        assertThatThrownBy(() -> from.next(event)).isInstanceOf(InvalidGameStatusTransitionException.class);
    }

    @ParameterizedTest
    @EnumSource(value = GameStatus.class, names = "CANCELLED", mode = EnumSource.Mode.EXCLUDE)
    void onlyACancelledGame_isResumed(GameStatus from) {
        assertThatThrownBy(() -> from.next(GameLifecycleEvent.RESUME))
                .isInstanceOf(InvalidGameStatusTransitionException.class);
    }
}
