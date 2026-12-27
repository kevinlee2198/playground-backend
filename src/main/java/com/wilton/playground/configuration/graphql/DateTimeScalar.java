package com.wilton.playground.configuration.graphql;

import graphql.GraphQLContext;
import graphql.execution.CoercedVariables;
import graphql.language.StringValue;
import graphql.language.Value;
import graphql.schema.Coercing;
import graphql.schema.CoercingParseLiteralException;
import graphql.schema.CoercingParseValueException;
import graphql.schema.CoercingSerializeException;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;

public class DateTimeScalar implements Coercing<Instant, String> {
    private static final String MALFORMED = "Not an ISO 8601 date and time";

    @Override
    public String serialize(Object dataFetcherResult, GraphQLContext graphQLContext, Locale locale)
            throws CoercingSerializeException {
        if (dataFetcherResult instanceof Instant instant) {
            return DateTimeFormatter.ISO_INSTANT.format(instant);
        } else {
            return Coercing.super.serialize(dataFetcherResult, graphQLContext, locale);
        }
    }

    @Override
    public Instant parseValue(Object input, GraphQLContext graphQLContext, Locale locale)
            throws CoercingParseValueException {
        try {
            return Instant.parse(input.toString());
        } catch (DateTimeParseException _) {
            throw new CoercingParseValueException(MALFORMED);
        }
    }

    @Override
    public Instant parseLiteral(
            Value<?> input, CoercedVariables variables, GraphQLContext graphQLContext, Locale locale)
            throws CoercingParseLiteralException {
        if (input instanceof StringValue stringValue) {
            try {
                return Instant.parse(stringValue.getValue());
            } catch (DateTimeParseException _) {
                throw new CoercingParseLiteralException(MALFORMED);
            }
        } else {
            return Coercing.super.parseLiteral(input, variables, graphQLContext, locale);
        }
    }
}
