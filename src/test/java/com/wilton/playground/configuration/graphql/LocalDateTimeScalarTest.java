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
import java.time.LocalDateTime;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class LocalDateTimeScalarTest {

    private final LocalDateTimeScalar scalar = new LocalDateTimeScalar();

    @ParameterizedTest
    @CsvSource({
        "2026-07-04T19:00, 2026-07-04T19:00",
        "2026-07-04T19:00:00, 2026-07-04T19:00",
        "2026-07-04T19:00:30, 2026-07-04T19:00:30",
        "2026-07-04T19:00:30.123, 2026-07-04T19:00:30"
    })
    void aClockTime_isReadAndSentBackToTheSecond(String typed, String sentBack) {
        LocalDateTime clockTime = LocalDateTime.parse(typed);

        assertThat(parseValue(typed)).isEqualTo(clockTime);
        assertThat(parseLiteral(StringValue.of(typed))).isEqualTo(clockTime);
        assertThat(scalar.serialize(clockTime, GraphQLContext.getDefault(), Locale.ROOT))
                .isEqualTo(sentBack);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "2026-07-04T19:00:00Z",
                "2026-07-04T19:00:00+02:00",
                "2026-07-04",
                "2026-02-30T19:00",
                "2026-07-04T24:00",
                "+999999999-12-31T23:59:59",
                "-0001-01-01T00:00",
                "soon",
                ""
            })
    void anythingElse_isRefused_withoutRepeatingIt(String typed) {
        assertThatThrownBy(() -> parseValue(typed))
                .isInstanceOf(CoercingParseValueException.class)
                .hasMessage("Not a day and a clock time without a zone")
                .hasNoCause();
        assertThatThrownBy(() -> parseLiteral(StringValue.of(typed)))
                .isInstanceOf(CoercingParseLiteralException.class)
                .hasMessage("Not a day and a clock time without a zone")
                .hasNoCause();
    }

    @Test
    void aNumber_isRefused() {
        assertThatThrownBy(() -> parseValue(1783191600)).isInstanceOf(CoercingParseValueException.class);
        assertThatThrownBy(() -> parseLiteral(IntValue.of(1783191600)))
                .isInstanceOf(CoercingParseLiteralException.class);
    }

    private LocalDateTime parseValue(Object input) {
        return scalar.parseValue(input, GraphQLContext.getDefault(), Locale.ROOT);
    }

    private LocalDateTime parseLiteral(Value<?> input) {
        return scalar.parseLiteral(input, CoercedVariables.emptyVariables(), GraphQLContext.getDefault(), Locale.ROOT);
    }
}
