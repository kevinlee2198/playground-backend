package com.wilton.playground.league.competition.controller.dto;

/**
 * GraphQL enum for filtering league membership rows by lifecycle state. Maps directly to
 * {@code League.members(status:)} schema argument.
 */
public enum LeagueMembershipStatus {
    ACTIVE,
    DEPARTED
}
