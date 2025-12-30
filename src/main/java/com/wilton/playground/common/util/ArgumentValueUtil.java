package com.wilton.playground.common.util;

import java.util.function.Consumer;
import org.springframework.graphql.data.ArgumentValue;

public final class ArgumentValueUtil {

    public static <T> void callIfNotOmitted(ArgumentValue<T> argumentValue, Consumer<T> consumer) {
        callIfNotOmitted(argumentValue, consumer, null);
    }

    public static <T> void callIfNotOmitted(ArgumentValue<T> argumentValue, Consumer<T> consumer, T nullFallback) {
        if (argumentValue == null || argumentValue.isEmpty()) {
            consumer.accept(nullFallback);
        } else if (argumentValue.isPresent()) {
            consumer.accept(argumentValue.value());
        }
    }
}
