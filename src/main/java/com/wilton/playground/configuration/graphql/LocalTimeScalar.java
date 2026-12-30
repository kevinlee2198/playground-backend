package com.wilton.playground.configuration.graphql;

import graphql.GraphQLContext;
import graphql.execution.CoercedVariables;
import graphql.language.StringValue;
import graphql.language.Value;
import graphql.schema.Coercing;
import graphql.schema.CoercingParseLiteralException;
import graphql.schema.CoercingParseValueException;
import graphql.schema.CoercingSerializeException;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.Locale;

public class LocalTimeScalar implements Coercing<LocalTime, String> {

    private static final String REFUSED = "Not a clock time without a zone";

    @Override
    public String serialize(Object dataFetcherResult, GraphQLContext graphQLContext, Locale locale)
            throws CoercingSerializeException {
        if (dataFetcherResult instanceof LocalTime localTime) {
            return localTime.truncatedTo(ChronoUnit.SECONDS).toString();
        } else {
            return Coercing.super.serialize(dataFetcherResult, graphQLContext, locale);
        }
    }

    @Override
    public LocalTime parseValue(Object input, GraphQLContext graphQLContext, Locale locale)
            throws CoercingParseValueException {
        try {
            return LocalTime.parse(input.toString());
        } catch (DateTimeParseException _) {
            throw new CoercingParseValueException(REFUSED);
        }
    }

    @Override
    public LocalTime parseLiteral(
            Value<?> input, CoercedVariables variables, GraphQLContext graphQLContext, Locale locale)
            throws CoercingParseLiteralException {
        if (!(input instanceof StringValue stringValue)) {
            throw new CoercingParseLiteralException(REFUSED);
        }
        try {
            return LocalTime.parse(stringValue.getValue());
        } catch (DateTimeParseException _) {
            throw new CoercingParseLiteralException(REFUSED);
        }
    }
}
