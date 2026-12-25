package com.wilton.playground.statistic.domain;

import java.util.List;
import java.util.Objects;

public final class StatRuleChecker {

    private StatRuleChecker() {}

    public static <T> List<StatRule> brokenRules(StatSheet<T> sheet, T row) {
        return sheet.rules().stream().filter(rule -> isBroken(rule, sheet, row)).toList();
    }

    private static <T> boolean isBroken(StatRule rule, StatSheet<T> sheet, T row) {
        Integer limit =
                switch (rule) {
                    case StatRule.NotMore notMore ->
                        sheet.field(notMore.limit()).read(row);
                    case StatRule.AtMostOne _ -> 1;
                };
        long total = rule.parts().stream()
                .map(part -> sheet.field(part).read(row))
                .filter(Objects::nonNull)
                .mapToLong(Integer::longValue)
                .sum();
        return limit != null && total > limit;
    }
}
