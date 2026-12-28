package com.wilton.playground.common.util;

import com.wilton.playground.common.exception.NullNotAllowedException;
import java.util.function.Consumer;
import java.util.function.Function;
import org.springframework.graphql.data.ArgumentValue;

public final class ArgumentValueUtil {

    private ArgumentValueUtil() {}

    public static <T> void callIfNotOmittedRejectNull(
            ArgumentValue<T> argumentValue, Consumer<T> consumer, String fieldName) {
        if (argumentValue == null) {
            throw new IllegalArgumentException("ArgumentValue must not be null");
        } else if (argumentValue.isEmpty()) {
            throw new NullNotAllowedException(fieldName);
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
    }

    public static <T, R> ArgumentValue<R> convertIfPresent(ArgumentValue<T> argumentValue, Function<T, R> conversion) {
        if (argumentValue == null || argumentValue.isOmitted()) {
            return ArgumentValue.omitted();
        }
        return ArgumentValue.ofNullable(argumentValue.isEmpty() ? null : conversion.apply(argumentValue.value()));
    }
}
