package com.wilton.playground.core.domain.score;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.argumentSet;

import com.wilton.playground.core.domain.score.GameScoreResult.NotEntered;
import com.wilton.playground.core.domain.score.GameScoreResult.Tie;
import com.wilton.playground.core.domain.score.GameScoreResult.Winner;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class GameScoreResultTest {

    private static final List<Long> TWO_SIDES = List.of(1L, 2L);

    @ParameterizedTest
    @MethodSource
    void between_readsTheResult(List<Long> sideIds, Map<Long, Integer> totals, GameScoreResult expected) {
        assertThat(GameScoreResult.between(sideIds, totals)).isEqualTo(expected);
    }

    static Stream<Arguments> between_readsTheResult() {
        return Stream.of(
                argumentSet("one side", List.of(1L), Map.of(1L, 3), new NotEntered()),
                argumentSet("three sides", List.of(1L, 2L, 3L), Map.of(1L, 3, 2L, 2, 3L, 1), new NotEntered()),
                argumentSet("second missing", TWO_SIDES, Map.of(1L, 3), new NotEntered()),
                argumentSet("first missing", TWO_SIDES, Map.of(2L, 3), new NotEntered()),
                argumentSet("equal", TWO_SIDES, Map.of(1L, 300, 2L, 300), new Tie()),
                argumentSet("first higher", TWO_SIDES, Map.of(1L, 3, 2L, 2), new Winner(1L)),
                argumentSet("second higher", TWO_SIDES, Map.of(1L, 2, 2L, 3), new Winner(2L)),
                argumentSet("0-0", TWO_SIDES, Map.of(1L, 0, 2L, 0), new Tie()));
    }
}
