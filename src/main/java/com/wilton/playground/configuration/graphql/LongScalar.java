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
        return switch (dataFetcherResult) {
            case Long longValue ->
                longValue >= JS_MIN_SAFE_INTEGER && longValue <= JS_MAX_SAFE_INTEGER ? longValue : longValue.toString();
            case Number numberValue -> {
                long l = numberValue.longValue();
                yield l >= JS_MIN_SAFE_INTEGER && l <= JS_MAX_SAFE_INTEGER ? l : Long.toString(l);
            }
            default -> Coercing.super.serialize(dataFetcherResult, graphQLContext, locale);
        };
    }

    @Override
    public @Nullable Long parseValue(
            @NonNull Object input, @NonNull GraphQLContext graphQLContext, @NonNull Locale locale)
            throws CoercingParseValueException {
        return switch (input) {
            case Number n -> n.longValue();
            case String s -> {
                try {
                    yield Long.parseLong(s);
                } catch (NumberFormatException e) {
                    throw new CoercingParseValueException("Unable to parse value to Long: " + s, e);
                }
            }
            default -> throw new CoercingParseValueException("Unable to parse value to Long: " + input);
        };
    }

    @Override
    public @Nullable Long parseLiteral(
            @NonNull Value<?> input,
            @NonNull CoercedVariables variables,
            @NonNull GraphQLContext graphQLContext,
            @NonNull Locale locale)
            throws CoercingParseLiteralException {
        return switch (input) {
            case IntValue iv -> iv.getValue().longValue();
            case StringValue sv -> {
                try {
                    yield Long.parseLong(sv.getValue());
                } catch (NumberFormatException e) {
                    throw new CoercingParseLiteralException("Unable to parse literal to Long: " + sv.getValue(), e);
                }
            }
            default -> Coercing.super.parseLiteral(input, variables, graphQLContext, locale);
        };
    }
}
