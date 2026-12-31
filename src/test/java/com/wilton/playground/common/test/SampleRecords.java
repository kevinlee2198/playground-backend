package com.wilton.playground.common.test;

import java.lang.reflect.Constructor;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

public final class SampleRecords {

    private static final AtomicInteger NEXT = new AtomicInteger();

    private SampleRecords() {}

    public static <T> T sample(Class<T> recordType) {
        RecordComponent[] components = recordType.getRecordComponents();
        try {
            Constructor<T> constructor = recordType.getDeclaredConstructor(
                    Arrays.stream(components).map(RecordComponent::getType).toArray(Class<?>[]::new));
            constructor.setAccessible(true);
            return constructor.newInstance(Arrays.stream(components)
                    .map(component -> value(component.getGenericType()))
                    .toArray());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot build a sample of " + recordType.getName(), e);
        }
    }

    private static Object value(Type type) {
        int next = NEXT.incrementAndGet();
        if (type instanceof ParameterizedType parameterized) {
            if (parameterized.getRawType() == List.class) {
                Type element = parameterized.getActualTypeArguments()[0];
                return List.of(value(element), value(element));
            }
            if (parameterized.getRawType() == Set.class) {
                Type element = parameterized.getActualTypeArguments()[0];
                return Set.of(value(element), value(element));
            }
            if (parameterized.getRawType() == Map.class) {
                Type[] keyAndValue = parameterized.getActualTypeArguments();
                return Map.of(value(keyAndValue[0]), value(keyAndValue[1]));
            }
        }
        if (type instanceof Class<?> plain) {
            if (plain.isRecord()) {
                return sample(plain);
            }
            if (plain.isEnum()) {
                return plain.getEnumConstants()[0];
            }
            if (plain == Long.class || plain == long.class) {
                return (long) next;
            }
            if (plain == Integer.class || plain == int.class) {
                return next;
            }
            if (plain == boolean.class) {
                return true;
            }
            if (plain == String.class) {
                return "text" + next;
            }
            if (plain == UUID.class) {
                return UUID.randomUUID();
            }
            if (plain == Instant.class) {
                return Instant.parse("2026-05-01T18:00:00.123456Z").plusSeconds(next);
            }
            if (plain == LocalDate.class) {
                return LocalDate.of(2026, 5, 1).plusDays(next);
            }
        }
        throw new IllegalArgumentException("SampleRecords has no value for " + type.getTypeName() + ": add one");
    }
}
