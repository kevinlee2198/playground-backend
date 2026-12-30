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
import java.time.LocalTime;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class LocalTimeScalarTest {

    private final LocalTimeScalar scalar = new LocalTimeScalar();

    @ParameterizedTest
    @CsvSource({"19:00, 19:00", "19:00:00, 19:00", "00:00, 00:00", "19:00:30.123, 19:00:30"})
    void aClockTime_isReadAndSentBackToTheSecond(String typed, String sentBack) {
        LocalTime clockTime = LocalTime.parse(typed);

        assertThat(parseValue(typed)).isEqualTo(clockTime);
        assertThat(parseLiteral(StringValue.of(typed))).isEqualTo(clockTime);
        assertThat(scalar.serialize(clockTime, GraphQLContext.getDefault(), Locale.ROOT))
                .isEqualTo(sentBack);
    }

    @ParameterizedTest
    @ValueSource(strings = {"19:00Z", "19:00+02:00", "24:00", "7:00", "2026-07-04T19:00", "soon", ""})
    void anythingElse_isRefused_withoutRepeatingIt(String typed) {
        assertThatThrownBy(() -> parseValue(typed))
                .isInstanceOf(CoercingParseValueException.class)
                .hasMessage("Not a clock time without a zone")
                .hasNoCause();
        assertThatThrownBy(() -> parseLiteral(StringValue.of(typed)))
                .isInstanceOf(CoercingParseLiteralException.class)
                .hasMessage("Not a clock time without a zone")
                .hasNoCause();
    }

    @Test
    void aNumber_isRefused() {
        assertThatThrownBy(() -> parseValue(1900)).isInstanceOf(CoercingParseValueException.class);
        assertThatThrownBy(() -> parseLiteral(IntValue.of(1900))).isInstanceOf(CoercingParseLiteralException.class);
    }

    private LocalTime parseValue(Object input) {
        return scalar.parseValue(input, GraphQLContext.getDefault(), Locale.ROOT);
    }

    private LocalTime parseLiteral(Value<?> input) {
        return scalar.parseLiteral(input, CoercedVariables.emptyVariables(), GraphQLContext.getDefault(), Locale.ROOT);
    }
}
