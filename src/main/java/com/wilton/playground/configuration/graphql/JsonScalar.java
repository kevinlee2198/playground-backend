package com.wilton.playground.configuration.graphql;

import static graphql.language.ObjectField.newObjectField;

import graphql.GraphQLContext;
import graphql.execution.CoercedVariables;
import graphql.language.ArrayValue;
import graphql.language.BooleanValue;
import graphql.language.EnumValue;
import graphql.language.FloatValue;
import graphql.language.IntValue;
import graphql.language.NullValue;
import graphql.language.ObjectValue;
import graphql.language.StringValue;
import graphql.language.Value;
import graphql.language.VariableReference;
import graphql.schema.Coercing;
import graphql.schema.CoercingParseLiteralException;
import graphql.schema.CoercingParseValueException;
import graphql.schema.CoercingSerializeException;
import graphql.util.FpKit;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.ObjectMapper;

public class JsonScalar implements Coercing<Object, Object> {
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    @Override
    public @Nullable Object serialize(
            @NonNull Object dataFetcherResult, @NonNull GraphQLContext graphQLContext, @NonNull Locale locale)
            throws CoercingSerializeException {
        // Ensure the object can be serialized to JSON
        try {
            return OBJECT_MAPPER.convertValue(dataFetcherResult, Map.class);
        } catch (IllegalArgumentException e) {
            throw new CoercingSerializeException("Unable to serialize object to JSON: " + e.getMessage());
        }
    }

    @Override
    public @Nullable Object parseValue(
            @NonNull Object input, @NonNull GraphQLContext graphQLContext, @NonNull Locale locale)
            throws CoercingParseValueException {
        // Input comes from variables
        if (input instanceof Map || input instanceof Iterable) {
            return input;
        }
        throw new CoercingSerializeException("Invalid input for JSON scalar");
    }

    @Override
    public @Nullable Object parseLiteral(
            @NonNull Value<?> input,
            @NonNull CoercedVariables variables,
            @NonNull GraphQLContext graphQLContext,
            @NonNull Locale locale)
            throws CoercingParseLiteralException {
        return switch (input) {
            case StringValue sv -> sv.getValue();
            case IntValue iv -> iv.getValue();
            case BooleanValue bv -> bv.isValue();
            case EnumValue ev -> ev.getName();
            case VariableReference vr -> variables.get(vr.getName());
            case ArrayValue av ->
                av.getValues().stream()
                        .map(v -> parseLiteral(v, variables, graphQLContext, locale))
                        .toList();
            case ObjectValue ov -> {
                Map<String, Object> parsedValues = new LinkedHashMap<>();
                ov.getObjectFields().forEach(fld -> {
                    Object parsedValue = fld.getValue() instanceof NullValue
                            ? null
                            : parseLiteral(fld.getValue(), variables, graphQLContext, locale);
                    parsedValues.put(fld.getName(), parsedValue);
                });
                yield parsedValues;
            }
            default -> Coercing.super.parseLiteral(input, variables, graphQLContext, locale);
        };
    }

    @Override
    public @NonNull Value<?> valueToLiteral(
            @NonNull Object input, @NonNull GraphQLContext graphQLContext, @NonNull Locale locale) {
        return switch (input) {
            case String s -> new StringValue(s);
            case Float f -> new FloatValue(BigDecimal.valueOf(f));
            case Double d -> new FloatValue(BigDecimal.valueOf(d));
            case BigDecimal bd -> new FloatValue(bd);
            case BigInteger bi -> new IntValue(bi);
            case Number n -> new IntValue(BigInteger.valueOf(n.longValue()));
            case Boolean b -> new BooleanValue(b);
            case Map<?, ?> m -> handleMap(m, graphQLContext, locale);
            default -> {
                if (FpKit.isIterable(input)) {
                    yield handleIterable(FpKit.toIterable(input), graphQLContext, locale);
                }
                yield Coercing.super.valueToLiteral(input, graphQLContext, locale);
            }
        };
    }

    private Value<?> handleMap(Map<?, ?> map, GraphQLContext graphQLContext, Locale locale) {
        ObjectValue.Builder builder = ObjectValue.newObjectValue();
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            String name = String.valueOf(entry.getKey());
            Value<?> value = valueToLiteral(entry.getValue(), graphQLContext, locale);

            builder.objectField(newObjectField().name(name).value(value).build());
        }
        return builder.build();
    }

    private Value<?> handleIterable(Iterable<?> input, GraphQLContext graphQLContext, Locale locale) {
        List<Value> values = new ArrayList<>();
        for (Object val : input) {
            values.add(valueToLiteral(val, graphQLContext, locale));
        }
        return ArrayValue.newArrayValue().values(values).build();
    }
}
