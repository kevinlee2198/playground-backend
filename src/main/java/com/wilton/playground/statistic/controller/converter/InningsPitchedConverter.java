package com.wilton.playground.statistic.controller.converter;

import com.wilton.playground.statistic.domain.baseball.BaseballPitchingStats;
import org.springframework.graphql.data.ArgumentValue;

/**
 * Converts between GraphQL baseball notation (e.g., 6.1 = 6⅓ innings)
 * and internal thirds representation (e.g., 19 = 6⅓ innings),
 * preserving ArgumentValue omitted/null semantics.
 */
final class InningsPitchedConverter {

    private InningsPitchedConverter() {}

    static ArgumentValue<Integer> toThirds(ArgumentValue<Float> inningsPitched) {
        if (!inningsPitched.isPresent()) {
            return ArgumentValue.omitted();
        }
        if (inningsPitched.value() == null) {
            return ArgumentValue.ofNullable(null);
        }
        return ArgumentValue.ofNullable(BaseballPitchingStats.inningsPitchedToThirds(inningsPitched.value()));
    }
}
