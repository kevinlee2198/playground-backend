package com.wilton.playground.common.domain.search;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;

public class AbstractFilterTest {
    @Test
    public void testIllegalField() {
        Exception exception = assertThrows(IllegalStateException.class, () ->
                SingleItemFilter.builder()
                        .operator(QueryOperator.EQUALS)
                        .value(1)
                        .build());
    }

    @Test
    public void testIllegalOperator() {
        Exception exception = assertThrows(IllegalStateException.class, () ->
                SingleItemFilter.builder()
                        .field(SampleSearchableField.NAME)
                        .operator(QueryOperator.GREATER_THAN)
                        .value("Kevin")
                        .build());
    }
}
