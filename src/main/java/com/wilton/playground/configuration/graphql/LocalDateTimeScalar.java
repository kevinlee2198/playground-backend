package com.wilton.playground.configuration.graphql;

import static java.time.temporal.ChronoField.YEAR;

import graphql.GraphQLContext;
import graphql.execution.CoercedVariables;
import graphql.language.StringValue;
import graphql.language.Value;
import graphql.schema.Coercing;
import graphql.schema.CoercingParseLiteralException;
import graphql.schema.CoercingParseValueException;
import graphql.schema.CoercingSerializeException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.time.temporal.ChronoUnit;
import java.util.Locale;

public class LocalDateTimeScalar implements Coercing<LocalDateTime, String> {

    private static final String REFUSED = "Not a day and a clock time without a zone";

    private static final DateTimeFormatter FOUR_DIGIT_YEAR = new DateTimeFormatterBuilder()
            .appendValue(YEAR, 4)
            .appendPattern("-MM-dd'T'")
            .append(DateTimeFormatter.ISO_LOCAL_TIME)
            .toFormatter(Locale.ROOT)
            .withResolverStyle(ResolverStyle.STRICT);

    @Override
    public String serialize(Object dataFetcherResult, GraphQLContext graphQLContext, Locale locale)
            throws CoercingSerializeException {
        if (dataFetcherResult instanceof LocalDateTime localDateTime) {
            return localDateTime.truncatedTo(ChronoUnit.SECONDS).toString();
        } else {
            return Coercing.super.serialize(dataFetcherResult, graphQLContext, locale);
        }
    }

    @Override
    public LocalDateTime parseValue(Object input, GraphQLContext graphQLContext, Locale locale)
            throws CoercingParseValueException {
        try {
            return LocalDateTime.parse(input.toString(), FOUR_DIGIT_YEAR);
        } catch (DateTimeParseException _) {
            throw new CoercingParseValueException(REFUSED);
        }
    }

    @Override
    public LocalDateTime parseLiteral(
            Value<?> input, CoercedVariables variables, GraphQLContext graphQLContext, Locale locale)
            throws CoercingParseLiteralException {
        if (!(input instanceof StringValue stringValue)) {
            throw new CoercingParseLiteralException(REFUSED);
        }
        try {
            return LocalDateTime.parse(stringValue.getValue(), FOUR_DIGIT_YEAR);
        } catch (DateTimeParseException _) {
            throw new CoercingParseLiteralException(REFUSED);
        }
    }
}
