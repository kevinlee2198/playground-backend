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

public class DateScalar implements Coercing<LocalDate, String> {
    @Override
    public String serialize(Object dataFetcherResult, GraphQLContext graphQLContext, Locale locale)
            throws CoercingSerializeException {
        if (dataFetcherResult instanceof LocalDate localDate) {
            return DateTimeFormatter.ISO_LOCAL_DATE.format(localDate);
        } else {
            return Coercing.super.serialize(dataFetcherResult, graphQLContext, locale);
        }
    }

    @Override
    public LocalDate parseValue(Object input, GraphQLContext graphQLContext, Locale locale)
            throws CoercingParseValueException {
        return LocalDate.parse(input.toString());
    }

    @Override
    public LocalDate parseLiteral(
            Value<?> input, CoercedVariables variables, GraphQLContext graphQLContext, Locale locale)
            throws CoercingParseLiteralException {
        if (input instanceof StringValue stringValue) {
            return LocalDate.parse(stringValue.getValue());
        } else {
            return Coercing.super.parseLiteral(input, variables, graphQLContext, locale);
        }
    }
}
