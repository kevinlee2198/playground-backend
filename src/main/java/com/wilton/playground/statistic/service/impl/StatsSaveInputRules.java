package com.wilton.playground.statistic.service.impl;

import com.wilton.playground.common.exception.InputViolation;
import com.wilton.playground.common.exception.InputViolationsException;
import com.wilton.playground.common.shared.ViolationCode;
import com.wilton.playground.statistic.service.dto.StatsChange;
import com.wilton.playground.statistic.service.dto.StatsSaveRequest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class StatsSaveInputRules {

    private static final int MIN_CHANGES = 1;
    private static final int MAX_CHANGES = 200;

    private StatsSaveInputRules() {}

    static void requireValid(StatsSaveRequest request) {
        List<InputViolation> violations = violations(request.changes());
        if (!violations.isEmpty()) {
            throw new InputViolationsException(violations);
        }
    }

    private static List<InputViolation> violations(List<StatsChange> changes) {
        if (changes.size() < MIN_CHANGES) {
            return List.of(InputViolation.atLeast(StatsInputPaths.STATS, ViolationCode.TOO_FEW, MIN_CHANGES));
        }
        if (changes.size() > MAX_CHANGES) {
            return List.of(InputViolation.atMost(StatsInputPaths.STATS, ViolationCode.TOO_MANY, MAX_CHANGES));
        }
        List<InputViolation> violations = new ArrayList<>();
        Set<Long> userIds = new HashSet<>();
        for (int index = 0; index < changes.size(); index++) {
            StatsChange change = changes.get(index);
            if (!userIds.add(change.userId())) {
                violations.add(new InputViolation(StatsInputPaths.row(index), ViolationCode.DUPLICATE));
            }
            for (int step = 0; step < change.increments().size(); step++) {
                if (change.set().containsKey(change.increments().get(step).field())) {
                    violations.add(new InputViolation(
                            StatsInputPaths.increment(index, step), ViolationCode.CONFLICTING_CHANGE));
                }
            }
            for (String field : change.expect().keySet()) {
                if (!change.set().containsKey(field)) {
                    violations.add(
                            new InputViolation(StatsInputPaths.expect(index, field), ViolationCode.EXPECT_WITHOUT_SET));
                }
            }
        }
        return violations;
    }
}
