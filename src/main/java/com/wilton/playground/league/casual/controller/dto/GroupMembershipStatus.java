package com.wilton.playground.league.casual.controller.dto;

/**
 * GraphQL enum for filtering group membership rows by lifecycle state. Maps directly to
 * {@code Group.members(status:)} schema argument.
 */
public enum GroupMembershipStatus {
    ACTIVE,
    DEPARTED
}
