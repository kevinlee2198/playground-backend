package com.wilton.playground.league.competition.service.dto;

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
