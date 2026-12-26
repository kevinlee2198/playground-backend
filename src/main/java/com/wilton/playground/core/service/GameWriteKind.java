package com.wilton.playground.core.service;

public enum GameWriteKind {
    EDIT,
    DELETE,
    START,
    END,
    CANCEL,
    FINALIZE,
    UNFINALIZE,
    /** The statistic saves: {@code save<Sport>Stats}. */
    STATS,
    ROSTER,
    INVITE,
    EDITORS,
    MEDIA
}
