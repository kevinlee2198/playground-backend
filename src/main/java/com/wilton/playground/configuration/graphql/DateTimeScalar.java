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
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

public class DateTimeScalar implements Coercing<Instant, String> {
    @Override
    public @Nullable String serialize(
            @NonNull Object dataFetcherResult, @NonNull GraphQLContext graphQLContext, @NonNull Locale locale)
            throws CoercingSerializeException {
        if (dataFetcherResult instanceof Instant) {
            return DateTimeFormatter.ISO_INSTANT.format((Instant) dataFetcherResult);
        } else {
            return Coercing.super.serialize(dataFetcherResult, graphQLContext, locale);
        }
    }

    @Override
    public @Nullable Instant parseValue(
            @NonNull Object input, @NonNull GraphQLContext graphQLContext, @NonNull Locale locale)
            throws CoercingParseValueException {
        return Instant.parse(input.toString());
    }

    @Override
    public @Nullable Instant parseLiteral(
            @NonNull Value<?> input,
            @NonNull CoercedVariables variables,
            @NonNull GraphQLContext graphQLContext,
            @NonNull Locale locale)
            throws CoercingParseLiteralException {
        if (input instanceof StringValue) {
            return Instant.parse(((StringValue) input).getValue());
        } else {
            return Coercing.super.parseLiteral(input, variables, graphQLContext, locale);
        }
    }
}
