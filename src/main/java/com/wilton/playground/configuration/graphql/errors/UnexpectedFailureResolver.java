package com.wilton.playground.configuration.graphql.errors;

import org.slf4j.event.Level;

class UnexpectedFailureResolver extends LoggingFailureResolver {

    UnexpectedFailureResolver() {
        super(GeneralError.INTERNAL_ERROR, Level.ERROR);
    }

    @Override
    boolean resolves(Throwable failure) {
        return true;
    }
}
