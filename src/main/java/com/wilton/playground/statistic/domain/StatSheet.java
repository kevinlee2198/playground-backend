package com.wilton.playground.statistic.domain;

import java.util.List;
import java.util.function.Supplier;

public record StatSheet<T>(Supplier<T> newRow, List<StatField<T>> fields, List<StatRule> rules) {

    public StatSheet {
        fields = List.copyOf(fields);
        rules = List.copyOf(rules);
    }

    public StatSheet(Supplier<T> newRow, List<StatField<T>> fields) {
        this(newRow, fields, List.of());
    }

    public StatField<T> field(String name) {
        return fields.stream()
                .filter(field -> field.name().equals(name))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Not a field of this statistics category"));
    }

    public boolean holdsAValue(T row) {
        return fields.stream().anyMatch(field -> field.read(row) != null);
    }
}
