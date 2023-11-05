package com.wilton.playground.common.domain.search;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertThrows;

public class MultipleItemFilterTest {
    @Test
    public void testNoValue() {
        Exception exception = assertThrows(IllegalStateException.class, () ->
                MultipleItemFilter.builder()
                        .field(SampleSearchableField.NAME)
                        .operator(QueryOperator.IN)
                        .build());
    }

    @Test
    public void testIncorrectValue() {
        Exception exception = assertThrows(IllegalStateException.class, () ->
                MultipleItemFilter.builder()
                        .field(SampleSearchableField.AGE)
                        .operator(QueryOperator.IN)
                        .values(Set.of("not a number", 1))
                        .build());
    }
}
