package com.wilton.playground.configuration.graphql;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import graphql.GraphQLContext;
import graphql.execution.CoercedVariables;
import graphql.language.IntValue;
import graphql.language.StringValue;
import graphql.language.Value;
import graphql.schema.CoercingParseLiteralException;
import graphql.schema.CoercingParseValueException;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PositiveIntScalarTest {

    private final PositiveIntScalar scalar = new PositiveIntScalar();

    @ParameterizedTest
    @ValueSource(ints = {1, 45, Integer.MAX_VALUE})
    void aNumberAboveZero_isRead(int number) {
        assertThat(parseValue(number)).isEqualTo(number);
        assertThat(parseLiteral(IntValue.of(number))).isEqualTo(number);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1, Integer.MIN_VALUE})
    void zeroOrLess_isRefused(int number) {
        assertThatThrownBy(() -> parseValue(number)).isInstanceOf(CoercingParseValueException.class);
        assertThatThrownBy(() -> parseLiteral(IntValue.of(number))).isInstanceOf(CoercingParseLiteralException.class);
    }

    @Test
    void anythingButAWholeNumber_isRefused() {
        assertThatThrownBy(() -> parseValue(2.5)).isInstanceOf(CoercingParseValueException.class);
        assertThatThrownBy(() -> parseValue("2")).isInstanceOf(CoercingParseValueException.class);
        assertThatThrownBy(() -> parseLiteral(StringValue.of("2"))).isInstanceOf(CoercingParseLiteralException.class);
    }

    private Integer parseValue(Object input) {
        return scalar.parseValue(input, GraphQLContext.getDefault(), Locale.ROOT);
    }

    private Integer parseLiteral(Value<?> input) {
        return scalar.parseLiteral(input, CoercedVariables.emptyVariables(), GraphQLContext.getDefault(), Locale.ROOT);
    }
}
