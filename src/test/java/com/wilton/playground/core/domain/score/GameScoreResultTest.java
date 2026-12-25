package com.wilton.playground.core.domain.score;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.core.domain.score.GameScoreResult.NotEntered;
import com.wilton.playground.core.domain.score.GameScoreResult.Tie;
import com.wilton.playground.core.domain.score.GameScoreResult.Winner;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class GameScoreResultTest {

    private static final List<Long> TWO_SIDES = List.of(1L, 2L);

    @Test
    void oneSide_isNotEntered() {
        assertThat(GameScoreResult.between(List.of(1L), Map.of(1L, 3))).isEqualTo(new NotEntered());
    }

    @Test
    void threeSides_areNotEntered() {
        assertThat(GameScoreResult.between(List.of(1L, 2L, 3L), Map.of(1L, 3, 2L, 2, 3L, 1)))
                .isEqualTo(new NotEntered());
    }

    @Test
    void oneOfTwoMissing_isNotEntered() {
        assertThat(GameScoreResult.between(TWO_SIDES, Map.of(1L, 3))).isEqualTo(new NotEntered());
        assertThat(GameScoreResult.between(TWO_SIDES, Map.of(2L, 3))).isEqualTo(new NotEntered());
    }

    @Test
    void equalTotals_areATie() {
        assertThat(GameScoreResult.between(TWO_SIDES, Map.of(1L, 300, 2L, 300))).isEqualTo(new Tie());
    }

    @Test
    void firstHigher_wins() {
        assertThat(GameScoreResult.between(TWO_SIDES, Map.of(1L, 3, 2L, 2))).isEqualTo(new Winner(1L));
    }

    @Test
    void secondHigher_wins() {
        assertThat(GameScoreResult.between(TWO_SIDES, Map.of(1L, 2, 2L, 3))).isEqualTo(new Winner(2L));
    }

    @Test
    void zeroToZero_isATie() {
        assertThat(GameScoreResult.between(TWO_SIDES, Map.of(1L, 0, 2L, 0))).isEqualTo(new Tie());
    }
}
