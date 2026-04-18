package com.wilton.playground.configuration.graphql;

import graphql.GraphQLContext;
import graphql.execution.CoercedVariables;
import graphql.language.StringValue;
import graphql.language.Value;
import graphql.schema.Coercing;
import graphql.schema.CoercingParseLiteralException;
import graphql.schema.CoercingParseValueException;
import graphql.schema.CoercingSerializeException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

public class DateScalar implements Coercing<LocalDate, String> {
    @Override
    public @Nullable String serialize(
            @NonNull Object dataFetcherResult, @NonNull GraphQLContext graphQLContext, @NonNull Locale locale)
            throws CoercingSerializeException {
        if (dataFetcherResult instanceof LocalDate localDate) {
            return DateTimeFormatter.ISO_LOCAL_DATE.format(localDate);
        } else {
            return Coercing.super.serialize(dataFetcherResult, graphQLContext, locale);
        }
    }

    @Override
    public @Nullable LocalDate parseValue(
            @NonNull Object input, @NonNull GraphQLContext graphQLContext, @NonNull Locale locale)
            throws CoercingParseValueException {
        return LocalDate.parse(input.toString());
    }

    @Override
    public @Nullable LocalDate parseLiteral(
            @NonNull Value<?> input,
            @NonNull CoercedVariables variables,
            @NonNull GraphQLContext graphQLContext,
            @NonNull Locale locale)
            throws CoercingParseLiteralException {
        if (input instanceof StringValue stringValue) {
            return LocalDate.parse(stringValue.getValue());
        } else {
            return Coercing.super.parseLiteral(input, variables, graphQLContext, locale);
        }
    }
}
