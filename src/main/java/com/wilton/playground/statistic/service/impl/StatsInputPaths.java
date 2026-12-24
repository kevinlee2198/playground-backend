package com.wilton.playground.statistic.service.impl;

import java.util.List;

final class StatsInputPaths {

    static final List<String> GAME_ID = List.of("gameId");
    static final List<String> REQUEST_ID = List.of("requestId");
    static final List<String> STATS = List.of("stats");

    private StatsInputPaths() {}

    static List<String> row(int index) {
        return List.of("stats", String.valueOf(index));
    }

    static List<String> set(int index, String field) {
        return List.of("stats", String.valueOf(index), "set", field);
    }

    static List<String> increment(int index, int step) {
        return List.of("stats", String.valueOf(index), "increments", String.valueOf(step));
    }

    static List<String> expect(int index, String field) {
        return List.of("stats", String.valueOf(index), "expect", field);
    }
}
