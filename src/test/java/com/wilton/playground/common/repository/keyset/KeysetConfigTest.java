package com.wilton.playground.common.repository.keyset;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Sort;

public class KeysetConfigTest {

    // Test entity for demonstration
    record UserSearchResult(String id, Double similarityScore, String username) {}

    @Test
    public void testSimpleColumnBuilder() {
        KeysetConfig<UserSearchResult> config = KeysetConfig.builder(UserSearchResult.class)
                .column("id", String.class, UserSearchResult::id)
                .build();

        assertNotNull(config);
        assertEquals(UserSearchResult.class, config.entityClass());
        assertEquals(1, config.columns().size());
    }

    @Test
    public void testNestedColumnBuilder() {
        KeysetConfig<UserSearchResult> config = KeysetConfig.builder(UserSearchResult.class)
                .column("similarity_score", Double.class)
                .extractor(UserSearchResult::similarityScore)
                .descending()
                .done()
                .column("id", String.class)
                .extractor(UserSearchResult::id)
                .descending()
                .done()
                .build();

        assertNotNull(config);
        assertEquals(2, config.columns().size());
        assertEquals("similarity_score", config.columns().get(0).columnName());
        assertEquals("id", config.columns().get(1).columnName());
    }

    @Test
    public void testExtractCursor() {
        KeysetConfig<UserSearchResult> config = KeysetConfig.builder(UserSearchResult.class)
                .column("similarity_score", Double.class)
                .extractor(UserSearchResult::similarityScore)
                .descending()
                .done()
                .column("id", String.class)
                .extractor(UserSearchResult::id)
                .descending()
                .done()
                .build();

        UserSearchResult result = new UserSearchResult("user123", 0.95, "john_doe");
        Map<String, Object> cursor = config.extractCursor(result);

        assertNotNull(cursor);
        assertEquals(2, cursor.size());
        assertEquals(0.95, cursor.get("similarity_score"));
        assertEquals("user123", cursor.get("id"));

        // Verify order preservation (LinkedHashMap)
        var keys = cursor.keySet().iterator();
        assertEquals("similarity_score", keys.next());
        assertEquals("id", keys.next());
    }

    @Test
    public void testGenerateOrderByClause() {
        KeysetConfig<UserSearchResult> config = KeysetConfig.builder(UserSearchResult.class)
                .column("similarity_score", Double.class)
                .extractor(UserSearchResult::similarityScore)
                .descending()
                .done()
                .column("id", String.class)
                .extractor(UserSearchResult::id)
                .descending()
                .done()
                .build();

        String orderByClause = config.generateOrderByClause();

        assertEquals("similarity_score DESC NULLS FIRST, id DESC NULLS FIRST", orderByClause);
    }

    @Test
    public void testGenerateOrderByClauseWithCustomNullHandling() {
        KeysetConfig<UserSearchResult> config = KeysetConfig.builder(UserSearchResult.class)
                .column("similarity_score", Double.class)
                .extractor(UserSearchResult::similarityScore)
                .descending()
                .nullsLast()
                .done()
                .column("id", String.class)
                .extractor(UserSearchResult::id)
                .ascending()
                .done()
                .build();

        String orderByClause = config.generateOrderByClause();

        assertEquals("similarity_score DESC NULLS LAST, id ASC NULLS LAST", orderByClause);
    }

    @Test
    public void testToSort() {
        KeysetConfig<UserSearchResult> config = KeysetConfig.builder(UserSearchResult.class)
                .column("similarity_score", Double.class)
                .extractor(UserSearchResult::similarityScore)
                .descending()
                .done()
                .column("id", String.class)
                .extractor(UserSearchResult::id)
                .descending()
                .done()
                .build();

        Sort sort = config.toSort();

        assertNotNull(sort);
        assertEquals(2, sort.stream().count());

        var orders = sort.stream().toList();
        assertEquals("similarity_score", orders.get(0).getProperty());
        assertEquals(Sort.Direction.DESC, orders.get(0).getDirection());
        assertEquals(Sort.NullHandling.NULLS_FIRST, orders.get(0).getNullHandling());

        assertEquals("id", orders.get(1).getProperty());
        assertEquals(Sort.Direction.DESC, orders.get(1).getDirection());
        assertEquals(Sort.NullHandling.NULLS_FIRST, orders.get(1).getNullHandling());
    }

    @Test
    public void testSqlColumnMapping() {
        KeysetConfig<UserSearchResult> config = KeysetConfig.builder(UserSearchResult.class)
                .column("score", Double.class)
                .sqlColumn("similarity_score")
                .extractor(UserSearchResult::similarityScore)
                .descending()
                .done()
                .build();

        assertEquals("score", config.columns().get(0).columnName());
        assertEquals("similarity_score", config.columns().get(0).sqlColumnName());

        String orderByClause = config.generateOrderByClause();
        assertEquals("similarity_score DESC NULLS FIRST", orderByClause);

        UserSearchResult result = new UserSearchResult("user123", 0.95, "john_doe");
        Map<String, Object> cursor = config.extractCursor(result);
        assertEquals(0.95, cursor.get("score")); // Uses logical name in cursor
    }

    @Test
    public void testColumnsAreImmutable() {
        KeysetConfig<UserSearchResult> config = KeysetConfig.builder(UserSearchResult.class)
                .column("id", String.class, UserSearchResult::id)
                .build();

        assertThrows(UnsupportedOperationException.class, () -> {
            config.columns().clear();
        });
    }

    @Test
    public void testNoColumnsThrowsException() {
        assertThrows(IllegalArgumentException.class, () -> {
            new KeysetConfig<>(UserSearchResult.class, null);
        });

        assertThrows(IllegalArgumentException.class, () -> {
            new KeysetConfig<>(UserSearchResult.class, java.util.List.of());
        });
    }

    @Test
    public void testExtractCursorWithNullValue() {
        KeysetConfig<UserSearchResult> config = KeysetConfig.builder(UserSearchResult.class)
                .column("similarity_score", Double.class)
                .extractor(UserSearchResult::similarityScore)
                .descending()
                .done()
                .column("id", String.class)
                .extractor(UserSearchResult::id)
                .descending()
                .done()
                .build();

        UserSearchResult result = new UserSearchResult("user123", null, "john_doe");
        Map<String, Object> cursor = config.extractCursor(result);

        assertNotNull(cursor);
        assertEquals(2, cursor.size());
        assertNull(cursor.get("similarity_score"));
        assertEquals("user123", cursor.get("id"));
    }

    @Test
    public void testMixedBuilderPatterns() {
        // Mix simple and nested column builders
        KeysetConfig<UserSearchResult> config = KeysetConfig.builder(UserSearchResult.class)
                .column("similarity_score", Double.class)
                .extractor(UserSearchResult::similarityScore)
                .descending()
                .done()
                .column("id", String.class, UserSearchResult::id) // Simple pattern
                .build();

        assertNotNull(config);
        assertEquals(2, config.columns().size());
        assertEquals("similarity_score", config.columns().get(0).columnName());
        assertEquals("id", config.columns().get(1).columnName());
    }
}
