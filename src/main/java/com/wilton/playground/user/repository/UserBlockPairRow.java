package com.wilton.playground.user.repository;

/** A block's two user ids, from {@link UserBlockRepository#findPairsBetween}. */
public interface UserBlockPairRow {

    Long getBlockerId();

    Long getBlockedId();
}
