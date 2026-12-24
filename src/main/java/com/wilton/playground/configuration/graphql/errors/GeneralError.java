package com.wilton.playground.configuration.graphql.errors;

import graphql.ErrorClassification;

enum GeneralError implements ErrorClassification {
    BAD_REQUEST("Request not accepted"),
    UNAUTHORIZED("Sign-in required"),
    FORBIDDEN("Not allowed"),
    NOT_FOUND("Not found"),
    UNAVAILABLE("Temporarily unavailable"),
    INTERNAL_ERROR("Something went wrong");

    private final String text;

    GeneralError(String text) {
        this.text = text;
    }

    String text() {
        return text;
    }

    static GeneralError of(ErrorClassification classification) {
        return switch (String.valueOf(classification)) {
            case "BAD_REQUEST",
                    "InvalidSyntax",
                    "ValidationError",
                    "OperationNotSupported",
                    "BadFaithIntrospection",
                    "IntrospectionDisabled" -> BAD_REQUEST;
            case "UNAUTHORIZED" -> UNAUTHORIZED;
            case "FORBIDDEN" -> FORBIDDEN;
            case "NOT_FOUND" -> NOT_FOUND;
            case "UNAVAILABLE" -> UNAVAILABLE;
            default -> INTERNAL_ERROR;
        };
    }
}
