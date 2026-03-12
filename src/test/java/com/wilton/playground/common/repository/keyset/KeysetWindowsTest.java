package com.wilton.playground.common.repository.keyset;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.domain.Scrollable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.KeysetScrollPosition;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;

class KeysetWindowsTest {

    private record Item(Long id, Double score) {}

    private final KeysetConfig<Item> config = KeysetConfig.builder(Item.class)
            .column("score", Double.class)
            .extractor(Item::score)
            .descending()
            .done()
            .column("id", Long.class)
            .extractor(Item::id)
            .descending()
            .done()
            .build();

    private Scrollable scrollable(int limit) {
        return new Scrollable(ScrollPosition.keyset(), Limit.of(limit), Sort.unsorted());
    }

    @Nested
    class Execute {

        @Test
        void emptyResults_returnsEmptyWindow() {
            Window<Item> window = KeysetWindows.execute(scrollable(10), config, (condition, fetchLimit) -> List.of());

            assertThat(window.getContent()).isEmpty();
            assertThat(window.hasNext()).isFalse();
        }

        @Test
        void fewerThanLimit_hasNextFalse() {
            List<Item> items = List.of(new Item(3L, 0.9), new Item(2L, 0.8), new Item(1L, 0.7));

            Window<Item> window = KeysetWindows.execute(scrollable(5), config, (condition, fetchLimit) -> items);

            assertThat(window.getContent()).hasSize(3);
            assertThat(window.hasNext()).isFalse();
        }

        @Test
        void exactlyLimit_hasNextFalse() {
            List<Item> items = List.of(new Item(3L, 0.9), new Item(2L, 0.8));

            Window<Item> window = KeysetWindows.execute(scrollable(2), config, (condition, fetchLimit) -> items);

            assertThat(window.getContent()).hasSize(2);
            assertThat(window.hasNext()).isFalse();
        }

        @Test
        void moreThanLimit_hasNextTrueAndTrimmed() {
            List<Item> items = List.of(new Item(3L, 0.9), new Item(2L, 0.8), new Item(1L, 0.7));

            Window<Item> window = KeysetWindows.execute(scrollable(2), config, (condition, fetchLimit) -> {
                assertThat(fetchLimit).isEqualTo(3);
                return items;
            });

            assertThat(window.getContent()).hasSize(2);
            assertThat(window.hasNext()).isTrue();
            assertThat(window.getContent().get(0).id()).isEqualTo(3L);
            assertThat(window.getContent().get(1).id()).isEqualTo(2L);
        }

        @Test
        void windowPositionsAreKeysetBased() {
            List<Item> items = List.of(new Item(3L, 0.9), new Item(2L, 0.8));

            Window<Item> window = KeysetWindows.execute(scrollable(5), config, (condition, fetchLimit) -> items);

            ScrollPosition pos = window.positionAt(0);
            assertThat(pos).isInstanceOf(KeysetScrollPosition.class);
            Map<String, Object> keys = ((KeysetScrollPosition) pos).getKeys();
            assertThat(keys).containsEntry("score", 0.9);
            assertThat(keys).containsEntry("id", 3L);
        }

        @Test
        void passesConditionFromScrollPosition() {
            var cursorPosition = ScrollPosition.forward(Map.of("score", 0.85, "id", 42L));
            var scrollable = new Scrollable(cursorPosition, Limit.of(10), Sort.unsorted());

            List<KeysetConditionBuilder.KeysetCondition> capturedConditions = new ArrayList<>();

            KeysetWindows.execute(scrollable, config, (condition, fetchLimit) -> {
                capturedConditions.add(condition);
                return List.of();
            });

            assertThat(capturedConditions).hasSize(1);
            assertThat(capturedConditions.getFirst().isEmpty()).isFalse();
            assertThat(capturedConditions.getFirst().sql()).contains("score");
        }
    }

    @Nested
    class ExecuteSimple {

        @Test
        void firstPage_passesCursorMapNull() {
            List<Map<String, Object>> capturedCursors = new ArrayList<>();

            KeysetWindows.executeSimple(scrollable(10), config, (cursorMap, fetchLimit) -> {
                capturedCursors.add(cursorMap);
                return List.of();
            });

            assertThat(capturedCursors).hasSize(1);
            assertThat(capturedCursors.getFirst()).isNull();
        }

        @Test
        void secondPage_passesCursorMap() {
            var cursorPosition = ScrollPosition.forward(Map.of("score", 0.85, "id", 42L));
            var scrollable = new Scrollable(cursorPosition, Limit.of(10), Sort.unsorted());

            List<Map<String, Object>> capturedCursors = new ArrayList<>();

            KeysetWindows.executeSimple(scrollable, config, (cursorMap, fetchLimit) -> {
                capturedCursors.add(cursorMap);
                return List.of();
            });

            assertThat(capturedCursors).hasSize(1);
            assertThat(capturedCursors.getFirst()).containsEntry("score", 0.85);
            assertThat(capturedCursors.getFirst()).containsEntry("id", 42L);
        }
    }

    @Nested
    class Empty {

        @Test
        void returnsEmptyWindowWithNoNext() {
            Window<Item> window = KeysetWindows.empty();
            assertThat(window.getContent()).isEmpty();
            assertThat(window.hasNext()).isFalse();
        }
    }

    @Nested
    class BuildWindow {

        @Test
        void withScrollable_usesScrollableLimit() {
            List<Item> items = List.of(new Item(3L, 0.9), new Item(2L, 0.8), new Item(1L, 0.7));

            Window<Item> window = KeysetWindows.buildWindow(items, scrollable(2), config);

            assertThat(window.getContent()).hasSize(2);
            assertThat(window.hasNext()).isTrue();
        }
    }
}
