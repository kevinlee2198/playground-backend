package com.wilton.playground.core.domain.score;

import java.util.Collection;
import java.util.Iterator;
import java.util.Map;

public sealed interface GameScoreResult {

    record NotEntered() implements GameScoreResult {}

    record Tie() implements GameScoreResult {}

    record Winner(Long sideId) implements GameScoreResult {}

    static GameScoreResult between(Collection<Long> sideIds, Map<Long, Integer> totals) {
        if (sideIds.size() != 2 || !totals.keySet().containsAll(sideIds)) {
            return new NotEntered();
        }
        Iterator<Long> sides = sideIds.iterator();
        Long first = sides.next();
        Long second = sides.next();
        int comparison = Integer.compare(totals.get(first), totals.get(second));
        if (comparison == 0) {
            return new Tie();
        }
        return new Winner(comparison > 0 ? first : second);
    }
}
