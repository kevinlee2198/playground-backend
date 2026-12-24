package com.wilton.playground.statistic.domain;

import java.util.List;

public sealed interface StatRule {

    List<String> parts();

    static StatRule madeOfAttempted(String made, String attempted) {
        return new NotMore(List.of(made), attempted);
    }

    record NotMore(List<String> parts, String limit) implements StatRule {

        public NotMore {
            parts = List.copyOf(parts);
        }
    }

    record AtMostOne(List<String> parts) implements StatRule {

        public AtMostOne {
            parts = List.copyOf(parts);
        }
    }
}
