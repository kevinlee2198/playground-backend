package com.wilton.playground.common.util;

import com.wilton.playground.common.exception.InvalidInputException;
import java.util.function.Consumer;
import org.springframework.graphql.data.ArgumentValue;

public final class ArgumentValueUtil {

    private ArgumentValueUtil() {}

    public static <T> void callIfNotOmittedRejectNull(
            ArgumentValue<T> argumentValue, Consumer<T> consumer, String fieldName) {
        if (argumentValue == null) {
            throw new IllegalArgumentException("ArgumentValue must not be null");
        } else if (argumentValue.isEmpty()) {
            throw new InvalidInputException(fieldName, "NULL_NOT_ALLOWED");
        } else if (argumentValue.isPresent()) {
            consumer.accept(argumentValue.value());
        }
    }

    public static <T> void callIfNotOmitted(ArgumentValue<T> argumentValue, Consumer<T> consumer) {
        callIfNotOmitted(argumentValue, consumer, null);
    }

    public static <T> void callIfNotOmitted(ArgumentValue<T> argumentValue, Consumer<T> consumer, T nullFallback) {
        if (argumentValue == null) {
            throw new IllegalArgumentException("ArgumentValue must not be null");
        } else if (argumentValue.isEmpty()) {
            consumer.accept(nullFallback);
        } else if (argumentValue.isPresent()) {
            consumer.accept(argumentValue.value());
        }
        // If omitted do nothing
    }
}
