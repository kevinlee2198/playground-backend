package com.wilton.playground.common.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.domain.KeysetScrollPosition;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.ScrollPosition.Direction;
import org.springframework.data.domain.Sort;

class ScrollableTest {

    private static final Sort BY_START = Sort.by("startDate", "id");

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void aCursorOfAnotherOrder_isInvalid(boolean forward) {
        KeysetScrollPosition ofAnotherOrder = position(Map.of("createdDate", "2026-01-01", "id", 7), forward);

        assertThatThrownBy(() -> new Scrollable(ofAnotherOrder, Limit.of(5), BY_START))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Invalid cursor.");
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void aCursorOfTheSameOrder_isKept_alsoWhereItsValueIsMissing(boolean forward) {
        Map<String, Object> keys = new HashMap<>();
        keys.put("startDate", null);
        keys.put("id", 7);
        KeysetScrollPosition ofThisOrder = position(keys, forward);

        assertThat(new Scrollable(ofThisOrder, Limit.of(5), BY_START).position())
                .isEqualTo(ofThisOrder);
    }

    @Test
    void theStartAndTheEndOfAList_fitEveryOrder() {
        KeysetScrollPosition start = ScrollPosition.keyset();

        assertThat(new Scrollable(start, Limit.of(5), BY_START).position()).isEqualTo(start);
        assertThat(new Scrollable(start.backward(), Limit.of(5), BY_START).position())
                .isEqualTo(start.backward());
    }

    private static KeysetScrollPosition position(Map<String, Object> keys, boolean forward) {
        return ScrollPosition.of(keys, forward ? Direction.FORWARD : Direction.BACKWARD);
    }
}
