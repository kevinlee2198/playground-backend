package com.wilton.playground.common.shared;

public enum ScoreKind {
    POINTS(999),
    SETS(25),
    TENNIS(25);

    private final int maxTotal;

    ScoreKind(int maxTotal) {
        this.maxTotal = maxTotal;
    }

    public boolean allowsTotal(int total) {
        return total >= 0 && total <= maxTotal;
    }
}
