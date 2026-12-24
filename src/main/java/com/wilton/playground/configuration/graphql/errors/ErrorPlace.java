package com.wilton.playground.configuration.graphql.errors;

import graphql.ExecutionInput;
import graphql.GraphQLError;
import graphql.normalized.ExecutableNormalizedField;
import graphql.normalized.ExecutableNormalizedOperationFactory;
import graphql.parser.Parser;
import graphql.schema.GraphQLSchema;
import java.util.List;
import java.util.stream.Collectors;

final class ErrorPlace {

    private static final String UNKNOWN = "an unknown field";

    private final ExecutionInput input;
    private final GraphQLSchema schema;
    private List<ExecutableNormalizedField> rootFields;

    ErrorPlace(ExecutionInput input, GraphQLSchema schema) {
        this.input = input;
        this.schema = schema;
    }

    String of(GraphQLError error) {
        if (rootFields == null) {
            rootFields = readRootFields();
        }
        return rootFields.isEmpty() ? UNKNOWN : namesOf(fieldsAt(error.getPath()));
    }

    private List<ExecutableNormalizedField> readRootFields() {
        try {
            return ExecutableNormalizedOperationFactory.createExecutableNormalizedOperationWithRawVariables(
                            schema,
                            Parser.parse(input.getQuery()),
                            input.getOperationName(),
                            input.getRawVariables(),
                            input.getGraphQLContext(),
                            input.getLocale())
                    .getTopLevelFields();
        } catch (RuntimeException | StackOverflowError _) {
            return List.of();
        }
    }

    private List<ExecutableNormalizedField> fieldsAt(List<Object> path) {
        if (path == null) {
            return rootFields;
        }
        List<ExecutableNormalizedField> found = rootFields;
        List<ExecutableNormalizedField> selected = rootFields;
        for (Object segment : path) {
            if (segment instanceof String resultKey) {
                List<ExecutableNormalizedField> named = selected.stream()
                        .filter(field -> field.getResultKey().equals(resultKey))
                        .toList();
                if (named.isEmpty()) {
                    return found;
                }
                found = named;
                selected = named.stream()
                        .flatMap(field -> field.getChildren().stream())
                        .toList();
            }
        }
        return found;
    }

    private static String namesOf(List<ExecutableNormalizedField> fields) {
        return fields.stream()
                .flatMap(field -> field.getObjectTypeNames().stream().map(type -> type + "." + field.getFieldName()))
                .distinct()
                .sorted()
                .collect(Collectors.joining(" or "));
    }
}
