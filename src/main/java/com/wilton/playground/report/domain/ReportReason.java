package com.wilton.playground.report.domain;

import java.util.Set;

public enum ReportReason {
    DANGER,
    INTIMATE_IMAGE,
    OTHER;

    public static final Set<ReportReason> URGENT = Set.of(DANGER, INTIMATE_IMAGE);
}
