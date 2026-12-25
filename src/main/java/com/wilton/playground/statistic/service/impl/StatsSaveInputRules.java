package com.wilton.playground.statistic.service.impl;

import com.wilton.playground.common.exception.InvalidRequestException;
import com.wilton.playground.statistic.service.dto.StatsChange;
import com.wilton.playground.statistic.service.dto.StatsSaveRequest;
import java.util.List;

final class StatsSaveInputRules {

    private static final int MAX_CHANGES = 200;

    private StatsSaveInputRules() {}

    static void requireValid(StatsSaveRequest request) {
        List<StatsChange> changes = request.changes();
        if (changes.isEmpty()
                || changes.size() > MAX_CHANGES
                || namesSomeoneTwice(changes)
                || changes.stream().anyMatch(StatsSaveInputRules::contradictsItself)) {
            throw new InvalidRequestException();
        }
    }

    private static boolean namesSomeoneTwice(List<StatsChange> changes) {
        return changes.stream().map(StatsChange::userId).distinct().count() < changes.size();
    }

    private static boolean contradictsItself(StatsChange change) {
        return change.increments().stream().anyMatch(increment -> change.set().containsKey(increment.field()))
                || !change.set().keySet().containsAll(change.expect().keySet());
    }
}
