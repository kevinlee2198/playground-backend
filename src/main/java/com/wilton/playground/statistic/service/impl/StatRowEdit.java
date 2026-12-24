package com.wilton.playground.statistic.service.impl;

import com.wilton.playground.common.exception.InputViolation;
import com.wilton.playground.common.shared.ViolationCode;
import com.wilton.playground.statistic.domain.AbstractStatistic;
import com.wilton.playground.statistic.domain.StatField;
import com.wilton.playground.statistic.domain.StatFieldKind;
import com.wilton.playground.statistic.domain.StatRule;
import com.wilton.playground.statistic.domain.StatRuleChecker;
import com.wilton.playground.statistic.domain.StatRuleChecker.BrokenRule;
import com.wilton.playground.statistic.domain.StatSheet;
import com.wilton.playground.statistic.service.dto.RefusedStatChange;
import com.wilton.playground.statistic.service.dto.StatIncrement;
import com.wilton.playground.statistic.service.dto.StatsChange;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;

final class StatRowEdit<T extends AbstractStatistic> {

    private static final int FAR_OUT_OF_RANGE = 1_000_000;

    private final StatSheet<T> sheet;
    private final T row;
    private final StatsChange change;
    private final int index;
    private final Map<String, List<String>> pathsOfAppliedFields = new HashMap<>();
    private final List<RefusedStatChange> refused = new ArrayList<>();
    private final List<InputViolation> violations = new ArrayList<>();

    private StatRowEdit(StatSheet<T> sheet, T row, StatsChange change, int index) {
        this.sheet = sheet;
        this.row = row;
        this.change = change;
        this.index = index;
    }

    static <T extends AbstractStatistic> StatRowEdit<T> apply(
            StatSheet<T> sheet, T row, StatsChange change, int index) {
        StatRowEdit<T> edit = new StatRowEdit<>(sheet, row, change, index);
        change.set().forEach((name, entered) -> edit.set(sheet.field(name), entered));
        edit.increment();
        row.recalculate();
        StatRuleChecker.brokenRules(sheet, row).forEach(edit::addBrokenRule);
        return edit;
    }

    List<RefusedStatChange> refused() {
        return refused;
    }

    List<InputViolation> violations() {
        return violations;
    }

    private void set(StatField<T> field, Object entered) {
        if (!holdsWhatIsExpected(field)) {
            refused.add(new RefusedStatChange(change.userId(), field.name()));
            return;
        }
        List<String> path = StatsInputPaths.set(index, field.name());
        if (entered == null) {
            write(field, null, path);
            return;
        }
        OptionalInt stored = field.kind().toStored(entered);
        if (stored.isPresent()) {
            write(field, stored.getAsInt(), path);
        } else {
            violations.add(new InputViolation(path, ViolationCode.INVALID_FORMAT));
        }
    }

    private boolean holdsWhatIsExpected(StatField<T> field) {
        if (!change.expect().containsKey(field.name())) {
            return true;
        }
        Integer current = field.read(row);
        Object expected = change.expect().get(field.name());
        return expected == null
                ? current == null
                : current != null && field.kind().toStored(expected).equals(OptionalInt.of(current));
    }

    private void increment() {
        Map<String, Long> totals = new LinkedHashMap<>();
        Map<String, List<String>> paths = new HashMap<>();
        for (int step = 0; step < change.increments().size(); step++) {
            StatIncrement increment = change.increments().get(step);
            totals.merge(increment.field(), (long) increment.by(), Long::sum);
            paths.put(increment.field(), StatsInputPaths.increment(index, step));
        }
        totals.forEach((name, total) -> {
            StatField<T> field = sheet.field(name);
            long sum = Objects.requireNonNullElse(field.read(row), 0) + total;
            write(field, Math.clamp(sum, -FAR_OUT_OF_RANGE, FAR_OUT_OF_RANGE), paths.get(name));
        });
    }

    private void write(StatField<T> field, Integer stored, List<String> path) {
        field.write(row, stored);
        pathsOfAppliedFields.put(field.name(), path);
        if (isOutOfRange(field)) {
            StatFieldKind kind = field.kind();
            violations.add(InputViolation.between(path, ViolationCode.OUT_OF_RANGE, kind.min(), kind.max()));
        }
    }

    private void addBrokenRule(BrokenRule broken) {
        switch (broken.rule()) {
            case StatRule.NotMore rule when isOutOfRange(sheet.field(rule.limit())) -> {}
            case StatRule.NotMore(ViolationCode code, List<String> parts, String limit) ->
                appliedPath(parts)
                        .map(path -> InputViolation.atMost(path, code, broken.limit()))
                        .or(() -> appliedPath(List.of(limit))
                                .map(path -> InputViolation.atLeast(path, code, broken.total())))
                        .ifPresent(violations::add);
            case StatRule.AtMostOne(ViolationCode code, List<String> flags) ->
                appliedPath(flags.stream().filter(this::isRaised).toList())
                        .map(path -> new InputViolation(path, code))
                        .ifPresent(violations::add);
        }
    }

    private Optional<List<String>> appliedPath(List<String> fields) {
        return fields.stream()
                .map(pathsOfAppliedFields::get)
                .filter(Objects::nonNull)
                .findFirst();
    }

    private boolean isOutOfRange(StatField<T> field) {
        Integer stored = field.read(row);
        return stored != null && !field.kind().accepts(stored);
    }

    private boolean isRaised(String flag) {
        return Objects.equals(sheet.field(flag).read(row), 1);
    }
}
