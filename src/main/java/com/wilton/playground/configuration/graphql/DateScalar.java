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
import java.time.format.DateTimeParseException;
import java.util.Locale;

public class DateScalar implements Coercing<LocalDate, String> {
    private static final String MALFORMED = "Not an ISO 8601 date";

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
        try {
            return LocalDate.parse(input.toString());
        } catch (DateTimeParseException _) {
            throw new CoercingParseValueException(MALFORMED);
        }
    }

    @Override
    public LocalDate parseLiteral(
            Value<?> input, CoercedVariables variables, GraphQLContext graphQLContext, Locale locale)
            throws CoercingParseLiteralException {
        if (input instanceof StringValue stringValue) {
            try {
                return LocalDate.parse(stringValue.getValue());
            } catch (DateTimeParseException _) {
                throw new CoercingParseLiteralException(MALFORMED);
            }
        }
        throw new CoercingParseLiteralException(MALFORMED);
    }
}
