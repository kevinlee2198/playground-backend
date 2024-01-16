package com.wilton.playground.configuration.graphql;

import com.netflix.graphql.dgs.DgsScalar;
import graphql.GraphQLContext;
import graphql.execution.CoercedVariables;
import graphql.language.ArrayValue;
import graphql.language.BooleanValue;
import graphql.language.EnumValue;
import graphql.language.FloatValue;
import graphql.language.IntValue;
import graphql.language.NullValue;
import graphql.language.ObjectField;
import graphql.language.ObjectValue;
import graphql.language.StringValue;
import graphql.language.Value;
import graphql.language.VariableReference;
import graphql.schema.Coercing;
import graphql.schema.CoercingParseLiteralException;
import graphql.schema.CoercingParseValueException;
import graphql.schema.CoercingSerializeException;
import graphql.util.FpKit;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

import static graphql.language.ObjectField.newObjectField;

/**
 * Heavily inspired by
 * <a href="https://github.com/graphql-java/graphql-java-extended-scalars/blob/master/src/main/java/graphql/scalars/object/ObjectScalar.java">The extended scalars library</a>
 */
@DgsScalar(name="Object")
public class ObjectScalar implements Coercing<Object, Object> {
    @Override
    public @Nullable Object serialize(@NotNull Object dataFetcherResult, @NotNull GraphQLContext graphQLContext, @NotNull Locale locale) throws CoercingSerializeException {
        return dataFetcherResult;
    }

    @Override
    public @Nullable Object parseValue(@NotNull Object input, @NotNull GraphQLContext graphQLContext, @NotNull Locale locale) throws CoercingParseValueException {
        return input;
    }

    @Override
    public @Nullable Object parseLiteral(@NotNull Value<?> input, @NotNull CoercedVariables variables, @NotNull GraphQLContext graphQLContext, @NotNull Locale locale) throws CoercingParseLiteralException {
        if (input instanceof StringValue) {
            return ((StringValue) input).getValue();
        } else if (input instanceof IntValue) {
            return ((IntValue) input).getValue();
        } else if (input instanceof BooleanValue) {
            return ((BooleanValue) input).isValue();
        } else if (input instanceof EnumValue) {
            return ((EnumValue) input).getName();
        } else if (input instanceof VariableReference) {
            String varName = ((VariableReference) input).getName();
            return variables.get(varName);
        } else if (input instanceof ArrayValue) {
            List<Value> values = ((ArrayValue) input).getValues();
            return values.stream()
                    .map(v -> parseLiteral(v, variables, graphQLContext, locale))
                    .collect(Collectors.toList());
        } else if (input instanceof ObjectValue) {
            List<ObjectField> values = ((ObjectValue) input).getObjectFields();
            Map<String, Object> parsedValues = new LinkedHashMap<>();
            values.forEach(fld -> {
                Object parsedValue;
                if (fld.getValue() instanceof NullValue) { // Nested NullValue inside ObjectValue
                    parsedValue = null;
                } else {
                    parsedValue = parseLiteral(fld.getValue(), variables, graphQLContext, locale);
                }
                parsedValues.put(fld.getName(), parsedValue);
            });
            return parsedValues;
        }

        return Coercing.super.parseLiteral(input, variables, graphQLContext, locale);
    }

    @Override
    public @NotNull Value<?> valueToLiteral(@NotNull Object input, @NotNull GraphQLContext graphQLContext, @NotNull Locale locale) {
        if (input instanceof String) {
            return new StringValue((String) input);
        } else if (input instanceof Float) {
            return new FloatValue(BigDecimal.valueOf((Float) input));
        } else if (input instanceof Double) {
            return new FloatValue(BigDecimal.valueOf((Double) input));
        } else if (input instanceof BigDecimal) {
            return new FloatValue((BigDecimal) input);
        } else if (input instanceof BigInteger) {
            return new IntValue((BigInteger) input);
        } else if (input instanceof Number) {
            long l = ((Number) input).longValue();
            return new IntValue(BigInteger.valueOf(l));
        } else if (input instanceof Boolean) {
            return new BooleanValue((Boolean) input);
        } else if (FpKit.isIterable(input)) {
            return handleIterable(FpKit.toIterable(input), graphQLContext, locale);
        } else if (input instanceof Map) {
            return handleMap((Map<?, ?>) input, graphQLContext, locale);
        }

        return Coercing.super.valueToLiteral(input, graphQLContext, locale);
    }

    private Value<?> handleMap(Map<?, ?> map, GraphQLContext graphQLContext, Locale locale) {
        ObjectValue.Builder builder = ObjectValue.newObjectValue();
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            String name = String.valueOf(entry.getKey());
            Value<?> value = valueToLiteral(entry.getValue(), graphQLContext, locale);

            builder.objectField(
                    newObjectField().name(name).value(value).build()
            );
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
