package com.wilton.playground.statistic.service.impl;

import com.wilton.playground.statistic.domain.AbstractStatistic;
import com.wilton.playground.statistic.domain.StatField;
import com.wilton.playground.statistic.domain.StatRuleChecker;
import com.wilton.playground.statistic.domain.StatSheet;
import com.wilton.playground.statistic.exception.StatsNotAcceptedException;
import com.wilton.playground.statistic.service.dto.RefusedStatChange;
import com.wilton.playground.statistic.service.dto.StatIncrement;
import com.wilton.playground.statistic.service.dto.StatsChange;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalInt;

final class StatRowEdit<T extends AbstractStatistic> {

    private static final int FAR_OUT_OF_RANGE = 1_000_000;

    private final StatSheet<T> sheet;
    private final T row;
    private final StatsChange change;
    private final List<RefusedStatChange> refused = new ArrayList<>();

    private StatRowEdit(StatSheet<T> sheet, T row, StatsChange change) {
        this.sheet = sheet;
        this.row = row;
        this.change = change;
    }

    static <T extends AbstractStatistic> List<RefusedStatChange> apply(StatSheet<T> sheet, T row, StatsChange change) {
        StatRowEdit<T> edit = new StatRowEdit<>(sheet, row, change);
        change.set().forEach((name, entered) -> edit.set(sheet.field(name), entered));
        edit.increment();
        row.recalculate();
        if (!StatRuleChecker.brokenRules(sheet, row).isEmpty()) {
            throw new StatsNotAcceptedException();
        }
        return edit.refused;
    }

    private void set(StatField<T> field, Object entered) {
        if (!holdsWhatIsExpected(field)) {
            refused.add(new RefusedStatChange(change.userId(), field.name()));
            return;
        }
        if (entered == null) {
            field.write(row, null);
            return;
        }
        write(field, field.kind().toStored(entered).orElseThrow(StatsNotAcceptedException::new));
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
        Map<String, Long> totals = new HashMap<>();
        for (StatIncrement increment : change.increments()) {
            totals.merge(increment.field(), (long) increment.by(), Long::sum);
        }
        totals.forEach((name, total) -> {
            StatField<T> field = sheet.field(name);
            long sum = Objects.requireNonNullElse(field.read(row), 0) + total;
            write(field, Math.clamp(sum, -FAR_OUT_OF_RANGE, FAR_OUT_OF_RANGE));
        });
    }

    private void write(StatField<T> field, int stored) {
        if (!field.kind().accepts(stored)) {
            throw new StatsNotAcceptedException();
        }
        field.write(row, stored);
    }
}
