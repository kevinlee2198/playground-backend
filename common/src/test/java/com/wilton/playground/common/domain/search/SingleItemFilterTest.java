package com.wilton.playground.common.domain.search;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;

public class SingleItemFilterTest {
    @Test
    public void testNoValue() {
        Exception exception = assertThrows(IllegalStateException.class, () ->
                SingleItemFilter.builder()
                        .field(SampleSearchableField.NAME)
                        .operator(QueryOperator.EQUALS)
                        .build());
    }

    @Test
    public void testIncorrectValue() {
        Exception exception = assertThrows(IllegalStateException.class, () ->
                SingleItemFilter.builder()
                        .field(SampleSearchableField.AGE)
                        .operator(QueryOperator.EQUALS)
                        .value("not a number")
                        .build());
    }
}
