package com.wilton.playground.configuration.api.exception;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.logging.FailureLog;
import com.wilton.playground.common.reference.RequestReference;
import java.net.URI;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.event.Level;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

@RestControllerAdvice
@Order(3)
class DefaultExceptionHandlerAdvice extends ResponseEntityExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(DefaultExceptionHandlerAdvice.class);

    @ExceptionHandler(Exception.class)
    public ProblemDetail handleBaseException(Exception e) {
        FailureLog.write(log, Level.ERROR, "REST request", RequestReference.current(), e);
        return ProblemDetail.forStatus(HttpStatus.INTERNAL_SERVER_ERROR);
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    public ProblemDetail handleResourceNotFoundException(ResourceNotFoundException e) {
        log.debug("Resource not found: {}", e.getMessage());
        ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
        problemDetail.setType(URI.create("not_found"));
        return problemDetail;
    }
}
