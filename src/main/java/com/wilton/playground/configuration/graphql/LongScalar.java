package com.wilton.playground.configuration.graphql;

import graphql.GraphQLContext;
import graphql.execution.CoercedVariables;
import graphql.language.IntValue;
import graphql.language.StringValue;
import graphql.language.Value;
import graphql.schema.Coercing;
import graphql.schema.CoercingParseLiteralException;
import graphql.schema.CoercingParseValueException;
import graphql.schema.CoercingSerializeException;
import java.util.Locale;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

public class LongScalar implements Coercing<Long, Object> {
    private static final long JS_MAX_SAFE_INTEGER = 9007199254740991L; // 2^53 - 1
    private static final long JS_MIN_SAFE_INTEGER = -9007199254740991L; // -(2^53 - 1)

    @Override
    public @Nullable Object serialize(
            @NonNull Object dataFetcherResult, @NonNull GraphQLContext graphQLContext, @NonNull Locale locale)
            throws CoercingSerializeException {
        if (dataFetcherResult instanceof Long longValue) {
            if (longValue >= JS_MIN_SAFE_INTEGER && longValue <= JS_MAX_SAFE_INTEGER) {
                return longValue;
            } else {
                return longValue.toString();
            }
        } else if (dataFetcherResult instanceof Number numberValue) {
            long longValue = numberValue.longValue();
            if (longValue >= JS_MIN_SAFE_INTEGER && longValue <= JS_MAX_SAFE_INTEGER) {
                return longValue;
            } else {
                return Long.toString(longValue);
            }
        } else {
            return Coercing.super.serialize(dataFetcherResult, graphQLContext, locale);
        }
    }

    @Override
    public @Nullable Long parseValue(
            @NonNull Object input, @NonNull GraphQLContext graphQLContext, @NonNull Locale locale)
            throws CoercingParseValueException {
        if (input instanceof Number numberValue) {
            return numberValue.longValue();
        } else if (input instanceof String stringValue) {
            try {
                return Long.parseLong(stringValue);
            } catch (NumberFormatException e) {
                throw new CoercingParseValueException("Unable to parse value to Long: " + stringValue, e);
            }
        } else {
            throw new CoercingParseValueException("Unable to parse value to Long: " + input);
        }
    }

    @Override
    public @Nullable Long parseLiteral(
            @NonNull Value<?> input,
            @NonNull CoercedVariables variables,
            @NonNull GraphQLContext graphQLContext,
            @NonNull Locale locale)
            throws CoercingParseLiteralException {
        if (input instanceof IntValue intValue) {
            return intValue.getValue().longValue();
        } else if (input instanceof StringValue stringValue) {
            try {
                return Long.parseLong(stringValue.getValue());
            } catch (NumberFormatException e) {
                throw new CoercingParseLiteralException(
                        "Unable to parse literal to Long: " + stringValue.getValue(), e);
            }
        } else {
            return Coercing.super.parseLiteral(input, variables, graphQLContext, locale);
        }
    }
}
