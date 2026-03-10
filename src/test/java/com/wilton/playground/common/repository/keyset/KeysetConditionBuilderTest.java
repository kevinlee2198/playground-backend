package com.wilton.playground.common.repository.keyset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.ScrollPosition;

class KeysetConditionBuilderTest {

    private record Item(Long id, Double score) {}

    // ---- Helper configs ----

    private KeysetConfig<Item> singleColumnDesc() {
        return KeysetConfig.builder(Item.class)
                .column("score", Double.class)
                .extractor(Item::score)
                .descending()
                .done()
                .build();
    }

    private KeysetConfig<Item> singleColumnAsc() {
        return KeysetConfig.builder(Item.class)
                .column("score", Double.class)
                .extractor(Item::score)
                .ascending()
                .done()
                .build();
    }

    private KeysetConfig<Item> singleColumnDescNullsLast() {
        return KeysetConfig.builder(Item.class)
                .column("score", Double.class)
                .extractor(Item::score)
                .descending()
                .nullsLast()
                .done()
                .build();
    }

    private KeysetConfig<Item> singleColumnAscNullsFirst() {
        return KeysetConfig.builder(Item.class)
                .column("score", Double.class)
                .extractor(Item::score)
                .ascending()
                .nullsFirst()
                .done()
                .build();
    }

    private KeysetConfig<Item> twoColumnDesc() {
        return KeysetConfig.builder(Item.class)
                .column("score", Double.class)
                .extractor(Item::score)
                .descending()
                .done()
                .column("id", Long.class)
                .extractor(Item::id)
                .descending()
                .done()
                .build();
    }

    // ---- Initial / empty position ----

    @Test
    void initialPosition_returnsEmpty() {
        var condition = KeysetConditionBuilder.build(ScrollPosition.keyset(), singleColumnDesc());
        assertThat(condition.isEmpty()).isTrue();
    }

    @Test
    void nullCursorValues_returnsEmpty() {
        var condition = KeysetConditionBuilder.build((Map<String, Object>) null, singleColumnDesc());
        assertThat(condition.isEmpty()).isTrue();
    }

    @Test
    void emptyCursorValues_returnsEmpty() {
        var condition = KeysetConditionBuilder.build(Map.of(), singleColumnDesc());
        assertThat(condition.isEmpty()).isTrue();
    }

    @Test
    void nonKeysetPosition_throwsException() {
        assertThatThrownBy(() -> KeysetConditionBuilder.build(ScrollPosition.offset(5), singleColumnDesc()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // ---- 8 NULL handling cases ----

    @Nested
    class NullHandlingCases {

        // Case 1: DESC + NULLS_FIRST + NULL cursor -> IS NOT NULL
        @Test
        void descNullsFirst_nullCursor_generatesIsNotNull() {
            Map<String, Object> cursor = new LinkedHashMap<>();
            cursor.put("score", null);

            var condition = KeysetConditionBuilder.build(cursor, singleColumnDesc());
            assertThat(condition.sql()).isEqualTo("score IS NOT NULL");
            assertThat(condition.parameters()).isEmpty();
        }

        // Case 2: DESC + NULLS_FIRST + non-null cursor -> col < val
        @Test
        void descNullsFirst_nonNullCursor_generatesLessThan() {
            var condition = KeysetConditionBuilder.build(Map.of("score", 0.85), singleColumnDesc());
            assertThat(condition.sql()).isEqualTo("score < :keyset_score");
            assertThat(condition.parameters()).containsEntry("keyset_score", 0.85);
        }

        // Case 3: DESC + NULLS_LAST + NULL cursor -> empty (nothing after NULL)
        @Test
        void descNullsLast_nullCursor_returnsEmpty() {
            Map<String, Object> cursor = new LinkedHashMap<>();
            cursor.put("score", null);

            var condition = KeysetConditionBuilder.build(cursor, singleColumnDescNullsLast());
            assertThat(condition.isEmpty()).isTrue();
        }

        // Case 4: DESC + NULLS_LAST + non-null cursor -> (col < val OR col IS NULL)
        @Test
        void descNullsLast_nonNullCursor_generatesLessThanOrIsNull() {
            var condition = KeysetConditionBuilder.build(Map.of("score", 0.85), singleColumnDescNullsLast());
            assertThat(condition.sql()).isEqualTo("(score < :keyset_score OR score IS NULL)");
            assertThat(condition.parameters()).containsEntry("keyset_score", 0.85);
        }

        // Case 5: ASC + NULLS_FIRST + NULL cursor -> IS NOT NULL
        @Test
        void ascNullsFirst_nullCursor_generatesIsNotNull() {
            Map<String, Object> cursor = new LinkedHashMap<>();
            cursor.put("score", null);

            var condition = KeysetConditionBuilder.build(cursor, singleColumnAscNullsFirst());
            assertThat(condition.sql()).isEqualTo("score IS NOT NULL");
            assertThat(condition.parameters()).isEmpty();
        }

        // Case 6: ASC + NULLS_FIRST + non-null cursor -> col > val
        @Test
        void ascNullsFirst_nonNullCursor_generatesGreaterThan() {
            var condition = KeysetConditionBuilder.build(Map.of("score", 0.5), singleColumnAscNullsFirst());
            assertThat(condition.sql()).isEqualTo("score > :keyset_score");
            assertThat(condition.parameters()).containsEntry("keyset_score", 0.5);
        }

        // Case 7: ASC + NULLS_LAST + NULL cursor -> empty
        @Test
        void ascNullsLast_nullCursor_returnsEmpty() {
            Map<String, Object> cursor = new LinkedHashMap<>();
            cursor.put("score", null);

            // ASC default null handling is NULLS_LAST
            var condition = KeysetConditionBuilder.build(cursor, singleColumnAsc());
            assertThat(condition.isEmpty()).isTrue();
        }

        // Case 8: ASC + NULLS_LAST + non-null cursor -> (col > val OR col IS NULL)
        @Test
        void ascNullsLast_nonNullCursor_generatesGreaterThanOrIsNull() {
            // ASC default null handling is NULLS_LAST
            var condition = KeysetConditionBuilder.build(Map.of("score", 0.5), singleColumnAsc());
            assertThat(condition.sql()).isEqualTo("(score > :keyset_score OR score IS NULL)");
            assertThat(condition.parameters()).containsEntry("keyset_score", 0.5);
        }
    }

    // ---- Multi-column row-value expansion ----

    @Nested
    class MultiColumnExpansion {

        @Test
        void twoColumns_generatesOrExpansion() {
            var cursor = new LinkedHashMap<String, Object>();
            cursor.put("score", 0.85);
            cursor.put("id", 42L);

            var condition = KeysetConditionBuilder.build(cursor, twoColumnDesc());

            // Expected: (score < :keyset_score) OR (score = :keyset_score AND id < :keyset_id)
            assertThat(condition.sql()).contains("score < :keyset_score");
            assertThat(condition.sql()).contains("score = :keyset_score AND id < :keyset_id");
            assertThat(condition.sql()).contains(" OR ");
            assertThat(condition.parameters()).containsEntry("keyset_score", 0.85);
            assertThat(condition.parameters()).containsEntry("keyset_id", 42L);
        }

        @Test
        void twoColumns_firstNull_generatesCorrectExpansion() {
            var cursor = new LinkedHashMap<String, Object>();
            cursor.put("score", null);
            cursor.put("id", 42L);

            var condition = KeysetConditionBuilder.build(cursor, twoColumnDesc());

            // First column (DESC NULLS_FIRST, null): IS NOT NULL
            // Second branch: first = NULL (IS NULL) AND id < val
            assertThat(condition.sql()).contains("score IS NOT NULL");
            assertThat(condition.sql()).contains("score IS NULL AND id < :keyset_id");
        }
    }

    // ---- Type normalization ----

    @Nested
    class TypeNormalization {

        @Test
        void bigDecimalNormalizesToDouble() {
            var cursor = Map.<String, Object>of("score", new java.math.BigDecimal("0.85"));

            var condition = KeysetConditionBuilder.build(cursor, singleColumnDesc());
            assertThat(condition.parameters().get("keyset_score")).isInstanceOf(Double.class);
            assertThat((Double) condition.parameters().get("keyset_score")).isEqualTo(0.85);
        }

        @Test
        void integerNormalizesToLong() {
            KeysetConfig<Item> config = KeysetConfig.builder(Item.class)
                    .column("id", Long.class)
                    .extractor(Item::id)
                    .descending()
                    .done()
                    .build();

            var condition = KeysetConditionBuilder.build(Map.<String, Object>of("id", 42), config);
            assertThat(condition.parameters().get("keyset_id")).isInstanceOf(Long.class);
            assertThat((Long) condition.parameters().get("keyset_id")).isEqualTo(42L);
        }
    }

    // ---- ScrollPosition integration ----

    @Test
    void keysetScrollPosition_extractsKeysCorrectly() {
        var position = ScrollPosition.forward(Map.of("score", 0.85));
        var condition = KeysetConditionBuilder.build(position, singleColumnDesc());
        assertThat(condition.sql()).isEqualTo("score < :keyset_score");
    }
}
