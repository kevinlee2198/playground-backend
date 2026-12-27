package com.wilton.playground.configuration.graphql;

import graphql.GraphQLContext;
import graphql.Scalars;
import graphql.execution.CoercedVariables;
import graphql.language.Value;
import graphql.schema.Coercing;
import graphql.schema.CoercingParseLiteralException;
import graphql.schema.CoercingParseValueException;
import graphql.schema.CoercingSerializeException;
import java.util.Locale;

public class PositiveIntScalar implements Coercing<Integer, Integer> {

    private static final String REFUSED = "Not a whole number above zero";

    private static final Coercing<?, ?> INT = Scalars.GraphQLInt.getCoercing();

    @Override
    public Integer serialize(Object dataFetcherResult, GraphQLContext graphQLContext, Locale locale)
            throws CoercingSerializeException {
        return (Integer) INT.serialize(dataFetcherResult, graphQLContext, locale);
    }

    @Override
    public Integer parseValue(Object input, GraphQLContext graphQLContext, Locale locale)
            throws CoercingParseValueException {
        Integer number = (Integer) INT.parseValue(input, graphQLContext, locale);
        if (number <= 0) {
            throw new CoercingParseValueException(REFUSED);
        }
        return number;
    }

    @Override
    public Integer parseLiteral(
            Value<?> input, CoercedVariables variables, GraphQLContext graphQLContext, Locale locale)
            throws CoercingParseLiteralException {
        Integer number = (Integer) INT.parseLiteral(input, variables, graphQLContext, locale);
        if (number <= 0) {
            throw new CoercingParseLiteralException(REFUSED);
        }
        return number;
    }
}
