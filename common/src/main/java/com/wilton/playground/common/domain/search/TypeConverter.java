package com.wilton.playground.common.domain.search;

import java.time.Instant;
import java.util.function.Function;

/**
 * Helps convert an arbitrary object to a specific type if possible
 */
public class TypeConverter {

    public static Long convertToLong(Object value) {
        return convert(value, Long.TYPE, (Object o) -> Long.parseLong(String.valueOf(o)));
    }

    public static Integer convertToInteger(Object value) {
        return convert(value, Integer.TYPE, (Object o) -> Integer.parseInt(String.valueOf(o)));
    }

    public static Double convertToDouble(Object value) {
        return convert(value, Double.class, (Object o) -> Double.parseDouble(String.valueOf(o)));
    }

    public static Instant convertToInstant(Object value) {
        return convert(value, Instant.class, (Object o) -> Instant.parse(String.valueOf(o)));
    }

    public static <R extends Enum<R>> R convertToEnum(Object value, Class<R> destinationEnum) {
        return convert(value, destinationEnum, (Object o) -> Enum.valueOf(destinationEnum, String.valueOf(o)));
    }

    public static String convertToString(Object value) {
        return convert(value, String.class, String::valueOf);
    }

    /**
     * Converts from an arbitrary object to a specific class
     * For example:
     *  "1" to 1L
     *  "2024-02-19T03:07:24.001Z" to Instant
     * @param value the value to be converted
     * @param clazz the class type to be converted to
     * @param convertingFunction a function that allows converting from the object type to the target class type
     * @return the value converted to the target class type
     * @param <R> the final class to convert to
     */
    public static <R> R convert(Object value, Class<R> clazz, Function<Object, R> convertingFunction) {
        if (value == null || clazz == null) {
            throw new IllegalArgumentException("value nor class cannot be null");
        }
        if (clazz.isInstance(value)) {
            return clazz.cast(value);
        } else {
            return convertingFunction.apply(value);
        }
    }
}
