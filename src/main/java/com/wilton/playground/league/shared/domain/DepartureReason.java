package com.wilton.playground.league.shared.domain;

public enum DepartureReason {
    LEFT,
    REMOVED;

    public static DepartureReason of(Membership membership) {
        if (membership.getEndedAt() == null) {
            return null;
        }
        return membership.getEndReason() == MembershipEndReason.REMOVED ? REMOVED : LEFT;
    }
}
