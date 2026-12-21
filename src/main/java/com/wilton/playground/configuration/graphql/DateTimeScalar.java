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
import java.util.Locale;

public class DateTimeScalar implements Coercing<Instant, String> {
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
        return Instant.parse(input.toString());
    }

    @Override
    public Instant parseLiteral(
            Value<?> input, CoercedVariables variables, GraphQLContext graphQLContext, Locale locale)
            throws CoercingParseLiteralException {
        if (input instanceof StringValue stringValue) {
            return Instant.parse(stringValue.getValue());
        } else {
            return Coercing.super.parseLiteral(input, variables, graphQLContext, locale);
        }
    }
}
