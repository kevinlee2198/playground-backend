package com.wilton.playground.resource.domain;

public enum ResourceStatus {
    REQUESTED,
    PERMANENT,
    /** An upload in parts that is over for everybody. Its row stays until storage was cleared a second time. */
    REMOVED
}
