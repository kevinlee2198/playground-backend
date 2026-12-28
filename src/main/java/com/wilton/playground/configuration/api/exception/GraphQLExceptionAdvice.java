package com.wilton.playground.configuration.api.exception;

import com.wilton.playground.common.exception.InvalidInputException;
import com.wilton.playground.common.exception.RefusedException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.logging.FailureLog;
import com.wilton.playground.common.reference.RequestReference;
import com.wilton.playground.common.security.SecurityUtil;
import graphql.GraphQLError;
import graphql.GraphqlErrorBuilder;
import graphql.schema.DataFetchingEnvironment;
import jakarta.validation.ConstraintViolationException;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.event.Level;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.graphql.data.method.annotation.GraphQlExceptionHandler;
import org.springframework.graphql.execution.ErrorType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.annotation.ControllerAdvice;

@ControllerAdvice
@Order(1)
class GraphQLExceptionAdvice {
    private static final Logger log = LoggerFactory.getLogger(GraphQLExceptionAdvice.class);

    @GraphQlExceptionHandler
    public GraphQLError handleResourceNotFoundException(ResourceNotFoundException ex, DataFetchingEnvironment env) {
        log.debug(
                "Resource not found at {}: {}",
                FailureLog.place(env),
                ex.getClass().getSimpleName());
        return error(ErrorType.NOT_FOUND, env);
    }

    @GraphQlExceptionHandler
    public GraphQLError handleRefusedException(RefusedException ex, DataFetchingEnvironment env) {
        log.debug("Refused at {}: {}", FailureLog.place(env), ex.getClass().getSimpleName());
        return error(ErrorType.BAD_REQUEST, env);
    }

    @GraphQlExceptionHandler
    public GraphQLError handleAccessDeniedException(AccessDeniedException ex, DataFetchingEnvironment env) {
        log.warn("Access denied at {}: {}", FailureLog.place(env), ex.getClass().getSimpleName());
        boolean needsSignIn = ex instanceof AuthorizationDeniedException
                && !SecurityUtil.isSignedIn(SecurityUtil.principalIn(env.getGraphQlContext()));
        return error(needsSignIn ? ErrorType.UNAUTHORIZED : ErrorType.FORBIDDEN, env);
    }

    @GraphQlExceptionHandler
    public GraphQLError handleInsufficientAuthenticationException(
            InsufficientAuthenticationException ex, DataFetchingEnvironment env) {
        log.warn("Unauthenticated access at {}", FailureLog.place(env));
        return error(ErrorType.UNAUTHORIZED, env);
    }

    @GraphQlExceptionHandler
    public GraphQLError handleAuthenticationException(AuthenticationException ex, DataFetchingEnvironment env) {
        log.warn(
                "Authentication failed at {}: {}",
                FailureLog.place(env),
                ex.getClass().getSimpleName());
        return error(ErrorType.UNAUTHORIZED, env);
    }

    @GraphQlExceptionHandler
    public GraphQLError handleDataIntegrityViolationException(
            DataIntegrityViolationException ex, DataFetchingEnvironment env) {
        FailureLog.write(log, Level.ERROR, FailureLog.place(env), RequestReference.of(env.getGraphQlContext()), ex);
        return error(ErrorType.BAD_REQUEST, env);
    }

    @GraphQlExceptionHandler
    public GraphQLError handleIllegalArgumentException(IllegalArgumentException ex, DataFetchingEnvironment env) {
        FailureLog.write(log, Level.WARN, FailureLog.place(env), RequestReference.of(env.getGraphQlContext()), ex);
        return error(ErrorType.BAD_REQUEST, env);
    }

    @GraphQlExceptionHandler
    public GraphQLError handleBindException(BindException ex, DataFetchingEnvironment env) {
        String fields = ex.getFieldErrors().stream().map(FieldError::getField).collect(Collectors.joining(", "));
        log.debug("Invalid argument value at {}: {}", FailureLog.place(env), fields);
        return error(ErrorType.BAD_REQUEST, env);
    }

    @GraphQlExceptionHandler
    public GraphQLError handleInvalidInputException(InvalidInputException ex, DataFetchingEnvironment env) {
        log.debug("Invalid input at {}: {} {}", FailureLog.place(env), ex.getField(), ex.getCode());
        return error(ErrorType.BAD_REQUEST, env);
    }

    @GraphQlExceptionHandler
    public GraphQLError handleConstraintViolationException(
            ConstraintViolationException ex, DataFetchingEnvironment env) {
        log.debug("{} constraint violations at {}", ex.getConstraintViolations().size(), FailureLog.place(env));
        return error(ErrorType.BAD_REQUEST, env);
    }

    private static GraphQLError error(ErrorType type, DataFetchingEnvironment env) {
        return GraphqlErrorBuilder.newError(env)
                .errorType(type)
                .message(type.name())
                .build();
    }
}
