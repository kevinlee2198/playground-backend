package com.wilton.playground.statistic.controller.converter;

import com.wilton.playground.statistic.domain.baseball.BaseballPitchingStats;
import org.springframework.graphql.data.ArgumentValue;

final class InningsPitchedConverter {

    private InningsPitchedConverter() {}

    static ArgumentValue<Integer> toThirds(ArgumentValue<Float> inningsPitched) {
        if (inningsPitched.isOmitted()) {
            return ArgumentValue.omitted();
        }
        if (inningsPitched.value() == null) {
            return ArgumentValue.ofNullable(null);
        }
        return ArgumentValue.ofNullable(BaseballPitchingStats.inningsPitchedToThirds(inningsPitched.value()));
    }
}
