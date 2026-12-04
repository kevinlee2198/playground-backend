package com.wilton.playground.core.service;

public enum GameWriteKind {
    EDIT,
    DELETE,
    START,
    END,
    CANCEL,
    FINALIZE,
    UNFINALIZE,
    SCORES,
    /** The statistic saves: {@code save<Sport>Stats} and {@code save<Sport>StatsBulk}. */
    STATS,
    ROSTER,
    INVITE
}
