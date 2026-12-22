package com.wilton.playground.configuration.api.exception;

import com.wilton.playground.common.controller.dto.error.InvalidInputError;
import com.wilton.playground.common.exception.InvalidInputException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import graphql.GraphQLError;
import graphql.schema.DataFetchingEnvironment;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.graphql.data.method.annotation.GraphQlExceptionHandler;
import org.springframework.graphql.execution.ErrorType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.annotation.ControllerAdvice;

@ControllerAdvice
@Order(1)
public class GraphQLExceptionAdvice {
    private static final Logger log = LoggerFactory.getLogger(GraphQLExceptionAdvice.class);

    @GraphQlExceptionHandler
    public GraphQLError handleResourceNotFoundException(ResourceNotFoundException ex, DataFetchingEnvironment env) {
        log.debug("Resource not found: {}", ex.getMessage());
        return GraphQLError.newError()
                .errorType(ErrorType.NOT_FOUND)
                .message(ex.getMessage())
                .path(env.getExecutionStepInfo().getPath())
                .location(env.getField().getSourceLocation())
                .build();
    }

    @GraphQlExceptionHandler
    public GraphQLError handleAccessDeniedException(AccessDeniedException ex, DataFetchingEnvironment env) {
        log.warn("Access denied at path {}: {}", env.getExecutionStepInfo().getPath(), ex.getMessage());
        return GraphQLError.newError()
                .errorType(ErrorType.FORBIDDEN)
                .message("You do not have permission to access this resource.")
                .path(env.getExecutionStepInfo().getPath())
                .location(env.getField().getSourceLocation())
                .build();
    }

    @GraphQlExceptionHandler
    public GraphQLError handleInsufficientAuthenticationException(
            InsufficientAuthenticationException ex, DataFetchingEnvironment env) {
        log.warn("Unauthenticated access at path {}", env.getExecutionStepInfo().getPath());
        return GraphQLError.newError()
                .errorType(ErrorType.UNAUTHORIZED)
                .message("Full authentication is required to access this resource.")
                .path(env.getExecutionStepInfo().getPath())
                .location(env.getField().getSourceLocation())
                .build();
    }

    @GraphQlExceptionHandler
    public GraphQLError handleAuthenticationException(AuthenticationException ex, DataFetchingEnvironment env) {
        log.warn("Authentication failed: {}", ex.getMessage());
        return GraphQLError.newError()
                .errorType(ErrorType.UNAUTHORIZED)
                .message("Authentication failed.")
                .path(env.getExecutionStepInfo().getPath())
                .location(env.getField().getSourceLocation())
                .build();
    }

    @GraphQlExceptionHandler
    public GraphQLError handleDataIntegrityViolationException(
            DataIntegrityViolationException ex, DataFetchingEnvironment env) {
        log.error(
                "Data integrity violation at path {}",
                env.getExecutionStepInfo().getPath(),
                ex);
        return GraphQLError.newError()
                .errorType(ErrorType.BAD_REQUEST)
                .message("Bad request")
                .path(env.getExecutionStepInfo().getPath())
                .location(env.getField().getSourceLocation())
                .build();
    }

    @GraphQlExceptionHandler
    public GraphQLError handleIllegalArgumentException(IllegalArgumentException ex, DataFetchingEnvironment env) {
        log.debug("Invalid argument at path {}: {}", env.getExecutionStepInfo().getPath(), ex.getMessage());
        return GraphQLError.newError()
                .errorType(ErrorType.BAD_REQUEST)
                .message(ex.getMessage())
                .path(env.getExecutionStepInfo().getPath())
                .location(env.getField().getSourceLocation())
                .build();
    }

    @GraphQlExceptionHandler
    public GraphQLError handleBindException(BindException ex, DataFetchingEnvironment env) {
        String fields = ex.getFieldErrors().stream().map(FieldError::getField).collect(Collectors.joining(", "));
        log.debug(
                "Invalid argument value at path {}: {}",
                env.getExecutionStepInfo().getPath(),
                fields);
        return GraphQLError.newError()
                .errorType(ErrorType.BAD_REQUEST)
                .message("Invalid value for: " + fields)
                .path(env.getExecutionStepInfo().getPath())
                .location(env.getField().getSourceLocation())
                .build();
    }

    @GraphQlExceptionHandler
    public GraphQLError handleInvalidInputException(InvalidInputException ex, DataFetchingEnvironment env) {
        log.debug("Invalid input at path {}: {}", env.getExecutionStepInfo().getPath(), ex.getMessage());
        Map<String, Object> extensions = new HashMap<>();
        extensions.put("code", ex.getCode());
        if (ex.getField() != null) {
            extensions.put("field", ex.getField());
        }
        return GraphQLError.newError()
                .errorType(ErrorType.BAD_REQUEST)
                .message(InvalidInputError.messageFor(ex.getCode()))
                .extensions(extensions)
                .path(env.getExecutionStepInfo().getPath())
                .location(env.getField().getSourceLocation())
                .build();
    }

    @GraphQlExceptionHandler
    public GraphQLError handleConstraintViolationException(
            ConstraintViolationException ex, DataFetchingEnvironment env) {
        String message = ex.getConstraintViolations().stream()
                .map(ConstraintViolation::getMessage)
                .collect(Collectors.joining("; "));
        log.debug(
                "Constraint violation at path {}: {}",
                env.getExecutionStepInfo().getPath(),
                message);
        return GraphQLError.newError()
                .errorType(ErrorType.BAD_REQUEST)
                .message(message)
                .path(env.getExecutionStepInfo().getPath())
                .location(env.getField().getSourceLocation())
                .build();
    }
}
