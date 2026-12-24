package com.wilton.playground.configuration.graphql.errors;

import com.wilton.playground.common.exception.TemporaryFailures;
import org.slf4j.event.Level;
import org.springframework.stereotype.Component;

@Component
class TemporaryFailureResolver extends LoggingFailureResolver {

    TemporaryFailureResolver() {
        super(GeneralError.UNAVAILABLE, Level.WARN);
    }

    @Override
    boolean resolves(Throwable failure) {
        return TemporaryFailures.isTemporary(failure);
    }
}
