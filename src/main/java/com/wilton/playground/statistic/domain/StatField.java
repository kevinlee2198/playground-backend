package com.wilton.playground.statistic.domain;

import java.util.function.BiConsumer;
import java.util.function.Function;

public record StatField<T>(
        String name, StatFieldKind kind, Function<T, Integer> storedValue, BiConsumer<T, Integer> store) {

    public static <T> StatField<T> count(String name, Function<T, Integer> getter, BiConsumer<T, Integer> setter) {
        return new StatField<>(name, StatFieldKind.COUNT, getter, setter);
    }

    public static <T> StatField<T> signedYards(
            String name, Function<T, Integer> getter, BiConsumer<T, Integer> setter) {
        return new StatField<>(name, StatFieldKind.SIGNED_YARDS, getter, setter);
    }

    public static <T> StatField<T> innings(
            String name, Function<T, Integer> thirdsGetter, BiConsumer<T, Integer> thirdsSetter) {
        return new StatField<>(name, StatFieldKind.INNINGS, thirdsGetter, thirdsSetter);
    }

    public static <T> StatField<T> flag(String name, Function<T, Boolean> getter, BiConsumer<T, Boolean> setter) {
        return new StatField<>(
                name,
                StatFieldKind.FLAG,
                row -> {
                    Boolean flag = getter.apply(row);
                    return flag == null ? null : Integer.valueOf(flag ? 1 : 0);
                },
                (row, stored) -> setter.accept(row, stored == null ? null : Boolean.valueOf(stored == 1)));
    }

    public Integer read(T row) {
        return storedValue.apply(row);
    }

    public void write(T row, Integer stored) {
        store.accept(row, stored);
    }
}
