package com.wilton.playground.common.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.wilton.playground.common.exception.InvalidInputException;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.data.ArgumentValue;

class ArgumentValueUtilTest {

    @Nested
    class CallIfNotOmitted {

        @Test
        void presentValue_callsConsumerWithValue() {
            AtomicReference<String> result = new AtomicReference<>();
            ArgumentValueUtil.callIfNotOmitted(ArgumentValue.ofNullable("hello"), result::set);
            assertEquals("hello", result.get());
        }

        @Test
        void nullValue_callsConsumerWithNull() {
            AtomicReference<String> result = new AtomicReference<>("initial");
            ArgumentValueUtil.callIfNotOmitted(ArgumentValue.ofNullable(null), result::set);
            assertNull(result.get());
        }

        @Test
        void omittedValue_doesNotCallConsumer() {
            AtomicReference<String> result = new AtomicReference<>("initial");
            ArgumentValueUtil.callIfNotOmitted(ArgumentValue.omitted(), result::set);
            assertEquals("initial", result.get());
        }

        @Test
        void nullArgumentValue_throws() {
            AtomicReference<String> result = new AtomicReference<>();
            assertThrows(IllegalArgumentException.class, () -> ArgumentValueUtil.callIfNotOmitted(null, result::set));
        }
    }

    @Nested
    class CallIfNotOmittedWithFallback {

        @Test
        void presentValue_callsConsumerWithValue() {
            AtomicReference<String> result = new AtomicReference<>();
            ArgumentValueUtil.callIfNotOmitted(ArgumentValue.ofNullable("hello"), result::set, "fallback");
            assertEquals("hello", result.get());
        }

        @Test
        void nullValue_callsConsumerWithFallback() {
            AtomicReference<String> result = new AtomicReference<>();
            ArgumentValueUtil.callIfNotOmitted(ArgumentValue.ofNullable(null), result::set, "fallback");
            assertEquals("fallback", result.get());
        }

        @Test
        void omittedValue_doesNotCallConsumer() {
            AtomicReference<String> result = new AtomicReference<>("initial");
            ArgumentValueUtil.callIfNotOmitted(ArgumentValue.omitted(), result::set, "fallback");
            assertEquals("initial", result.get());
        }

        @Test
        void nullArgumentValue_throws() {
            AtomicReference<String> result = new AtomicReference<>();
            assertThrows(
                    IllegalArgumentException.class,
                    () -> ArgumentValueUtil.callIfNotOmitted(null, result::set, "fallback"));
        }
    }

    @Nested
    class CallIfNotOmittedRejectNull {

        @Test
        void presentValue_callsConsumerWithValue() {
            AtomicReference<String> result = new AtomicReference<>();
            ArgumentValueUtil.callIfNotOmittedRejectNull(ArgumentValue.ofNullable("hello"), result::set, "field");
            assertEquals("hello", result.get());
        }

        @Test
        void callIfNotOmittedRejectNull_explicitNull_throwsInvalidInputWithField() {
            AtomicReference<String> result = new AtomicReference<>();
            InvalidInputException ex = assertThrows(
                    InvalidInputException.class,
                    () -> ArgumentValueUtil.callIfNotOmittedRejectNull(
                            ArgumentValue.ofNullable(null), result::set, "displayName"));
            assertEquals("displayName", ex.getField());
            assertEquals("NULL_NOT_ALLOWED", ex.getCode());
        }

        @Test
        void omittedValue_doesNotCallConsumer() {
            AtomicReference<String> result = new AtomicReference<>("initial");
            ArgumentValueUtil.callIfNotOmittedRejectNull(ArgumentValue.omitted(), result::set, "field");
            assertEquals("initial", result.get());
        }

        @Test
        void callIfNotOmittedRejectNull_nullArgumentValue_staysIllegalArgument() {
            AtomicReference<String> result = new AtomicReference<>();
            assertThrows(
                    IllegalArgumentException.class,
                    () -> ArgumentValueUtil.callIfNotOmittedRejectNull(null, result::set, "field"));
        }
    }
}
