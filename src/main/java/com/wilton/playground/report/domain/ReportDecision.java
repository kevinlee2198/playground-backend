package com.wilton.playground.report.domain;

public enum ReportDecision {
    DISMISS(false);

    private final boolean takesAction;

    ReportDecision(boolean takesAction) {
        this.takesAction = takesAction;
    }

    public boolean takesAction() {
        return takesAction;
    }
}
