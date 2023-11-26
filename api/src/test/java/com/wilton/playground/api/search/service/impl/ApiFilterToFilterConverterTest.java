package com.wilton.playground.api.search.service.impl;

import com.wilton.playground.api.search.controller.dto.ApiFilter;
import com.wilton.playground.api.search.service.impl.ApiFilterToFilterConverter;
import com.wilton.playground.common.domain.search.AbstractFilter;
import com.wilton.playground.common.domain.search.MultipleItemFilter;
import com.wilton.playground.common.domain.search.QueryOperator;
import com.wilton.playground.common.domain.search.SingleItemFilter;
import com.wilton.playground.game.domain.search.SearchableGameField;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class ApiFilterToFilterConverterTest {
    @Test
    public void testConvertSingleItemFilter() {
        ApiFilter apiFilter = new ApiFilter("id", QueryOperator.EQUALS, 1, Collections.emptySet());

        AbstractFilter<SearchableGameField> result = ApiFilterToFilterConverter.convert(apiFilter, SearchableGameField.class);
        assertEquals("id", result.getField().getField());
        assertEquals(QueryOperator.EQUALS, result.getOperator());
        assertEquals(1, ((SingleItemFilter<SearchableGameField>) result).getValue());
    }

    @Test
    public void testConvertSingleItemFilter2() {
        ApiFilter apiFilter = new ApiFilter("start_date", QueryOperator.GREATER_THAN, "2023", Collections.emptySet());

        AbstractFilter<SearchableGameField> result = ApiFilterToFilterConverter.convert(apiFilter, SearchableGameField.class);
        assertEquals("startDate", result.getField().getField());
        assertEquals(QueryOperator.GREATER_THAN, result.getOperator());
        assertEquals("2023", ((SingleItemFilter<SearchableGameField>) result).getValue());
    }

    @Test
    public void testConvertMultipleItemFilter() {
        ApiFilter apiFilter = new ApiFilter("id", QueryOperator.IN, null, Set.of(1, 2, 3));

        AbstractFilter<SearchableGameField> result = ApiFilterToFilterConverter.convert(apiFilter, SearchableGameField.class);
        assertEquals("id", result.getField().getField());
        assertEquals(QueryOperator.IN, result.getOperator());
        assertEquals(Set.of(1, 2, 3), ((MultipleItemFilter<SearchableGameField>) result).getValues());
    }
}
