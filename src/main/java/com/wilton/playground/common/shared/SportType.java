package com.wilton.playground.common.shared;

public enum SportType {
    BASEBALL(ScoreKind.POINTS),
    BASKETBALL(ScoreKind.POINTS),
    FOOTBALL(ScoreKind.POINTS),
    TENNIS(ScoreKind.TENNIS),
    PICKLEBALL(ScoreKind.SETS),
    VOLLEYBALL(ScoreKind.SETS),
    SOCCER(ScoreKind.POINTS);

    private final ScoreKind scoreKind;

    SportType(ScoreKind scoreKind) {
        this.scoreKind = scoreKind;
    }

    public ScoreKind scoreKind() {
        return scoreKind;
    }
}
