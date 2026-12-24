package com.wilton.playground.statistic.domain;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

public final class StatRuleChecker {

    private StatRuleChecker() {}

    public record BrokenRule(StatRule rule, long total, int limit) {}

    public static <T> List<BrokenRule> brokenRules(StatSheet<T> sheet, T row) {
        return sheet.rules().stream()
                .flatMap(rule -> check(rule, sheet, row).stream())
                .toList();
    }

    private static <T> Optional<BrokenRule> check(StatRule rule, StatSheet<T> sheet, T row) {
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
        return limit != null && total > limit ? Optional.of(new BrokenRule(rule, total, limit)) : Optional.empty();
    }
}
