package com.wilton.playground.league.competition.service.dto;

/**
 * What the viewer may do on one league game's result and schedule. Each flag is the Cerbos verdict ANDed with the
 * state rules the matching mutation enforces, so a true flag means the mutation does not fail on authorization or
 * state.
 */
public record LeagueGameCapabilities(
        boolean reportResult,
        boolean confirmResult,
        boolean disputeResult,
        boolean voidResult,
        boolean reschedule,
        boolean forfeit) {

    public static final LeagueGameCapabilities NONE =
            new LeagueGameCapabilities(false, false, false, false, false, false);
}
