package com.wilton.playground.api.query.converter;

import com.wilton.playground.api.graphql.game.dto.GameApiFilter;
import com.wilton.playground.api.graphql.query.converter.ApiFilterToFilterConverter;
import com.wilton.playground.api.graphql.query.dto.ApiFilter;
import com.wilton.playground.domain.search.AbstractFilter;
import com.wilton.playground.domain.search.MultipleItemFilter;
import com.wilton.playground.domain.search.QueryOperator;
import com.wilton.playground.domain.search.SingleItemFilter;
import com.wilton.playground.game.search.SearchableGameField;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class AbstractApiFilterToFilterConverterTest {
    @Test
    public void testConvertSingleItemFilter() {
        ApiFilter apiFilter = new GameApiFilter(SearchableGameField.ID, QueryOperator.EQUALS, 1);

        AbstractFilter<SearchableGameField> result = ApiFilterToFilterConverter.convert(apiFilter);
        assertEquals("id", result.getField().getField());
        assertEquals(QueryOperator.EQUALS, result.getOperator());
        assertEquals(1L, ((SingleItemFilter<SearchableGameField>) result).getValue());
    }

    @Test
    public void testConvertSingleItemFilter2() {
        ApiFilter apiFilter = new GameApiFilter(SearchableGameField.START_DATE, QueryOperator.GREATER_THAN, "2020-02-19T03:07:24.401Z");

        AbstractFilter<SearchableGameField> result = ApiFilterToFilterConverter.convert(apiFilter);
        assertEquals("startDate", result.getField().getField());
        assertEquals(QueryOperator.GREATER_THAN, result.getOperator());
        assertEquals(Instant.parse("2020-02-19T03:07:24.401Z"), ((SingleItemFilter<SearchableGameField>) result).getValue());
    }

    @Test
    public void testConvertMultipleItemFilter() {
        ApiFilter apiFilter = new GameApiFilter(SearchableGameField.ID, QueryOperator.IN, Set.of(1, 2, 3));

        AbstractFilter<SearchableGameField> result = ApiFilterToFilterConverter.convert(apiFilter);
        assertEquals("id", result.getField().getField());
        assertEquals(QueryOperator.IN, result.getOperator());

        Set<Long> expectedSet = Set.of(1L, 2L, 3L);
        for (Object o : ((MultipleItemFilter<SearchableGameField>) result).getValues()) {
            assertTrue(expectedSet.contains(o));
        }
    }
}
