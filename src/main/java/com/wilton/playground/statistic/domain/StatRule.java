package com.wilton.playground.statistic.domain;

import com.wilton.playground.common.shared.ViolationCode;
import java.util.List;

public sealed interface StatRule {

    ViolationCode code();

    List<String> parts();

    static StatRule madeOfAttempted(String made, String attempted) {
        return new NotMore(ViolationCode.MADE_EXCEEDS_ATTEMPTED, List.of(made), attempted);
    }

    record NotMore(ViolationCode code, List<String> parts, String limit) implements StatRule {

        public NotMore {
            parts = List.copyOf(parts);
        }
    }

    record AtMostOne(ViolationCode code, List<String> parts) implements StatRule {

        public AtMostOne {
            parts = List.copyOf(parts);
        }
    }
}
